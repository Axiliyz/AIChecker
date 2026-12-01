package com.blindjudge

import com.blindjudge.application.service.AIDetectionService
import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.RepositorySource
import com.blindjudge.infrastructure.ai_detection.JsonCodecs.given
import com.blindjudge.infrastructure.ai_detection.RuleEngineAdapter
import com.blindjudge.infrastructure.ai_detection.analysis.ScalaMetaAnalyzer
import com.blindjudge.infrastructure.ai_detection.git.GitMetadataReader
import com.blindjudge.infrastructure.ai_detection.git.RepositoryMaterializer
import com.blindjudge.infrastructure.ai_detection.git.RepositorySnapshotLoader
import com.blindjudge.infrastructure.ai_detection.rules.RuleCatalog
import com.blindjudge.domain.config.AppConfig
import com.blindjudge.infrastructure.config.AppConfigLoader
import com.blindjudge.infrastructure.report.HtmlReportRenderer
import com.blindjudge.infrastructure.report.TextReportRenderer
import java.awt.Desktop
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import scala.jdk.CollectionConverters.*
import zio.Console
import zio.ExitCode
import zio.ZIO
import zio.ZIOAppDefault

object Boot extends ZIOAppDefault:
  override def run =
    AppConfigLoader.load
      .mapError(e => DetectionError.InvalidInput(s"Failed to load config: $e"))
      .flatMap { config =>
        val service = buildService(config)
        getArgs.map(_.toList).flatMap { args =>
          CliArgs.parse(args) match
            case Left(message) =>
              Console
                .printLineError(message + System.lineSeparator() + CliArgs.usage)
                .mapError(e => DetectionError.InvalidInput(e.getMessage))
                .as(ExitCode.failure)
            case Right(command) =>
              val isBatch = command.source match
                case RepositorySource.Local(path) =>
                  // Папка с build.sbt сама является проектом, даже если в ней есть src/ со Scala-файлами
                  Files.isDirectory(path) && !Files.exists(path.resolve("build.sbt")) && submissionDirs(path).nonEmpty
                case _ => false
              if isBatch then runBatch(service, command) else runSingle(service, command)
        }
      }
      .catchAll(error => Console.printLineError(TextReportRenderer.renderError(error)).orDie.as(ExitCode.failure))

  private def buildService(config: AppConfig): AIDetectionService =
    val rules = RuleCatalog.configured(config.metrics)
    new AIDetectionService(
      repositoryMaterializer = new RepositoryMaterializer(config),
      snapshotLoader = new RepositorySnapshotLoader(config.analysis, new GitMetadataReader),
      ruleEngine = new RuleEngineAdapter(new ScalaMetaAnalyzer(config.analysis), rules, config.analysis.parallelism),
      config = config
    )

  private def runSingle(service: AIDetectionService, command: CliArgs.Command) =
    service
      .analyze(command.source)
      .flatMap { result =>
        val printEffect = Console
          .printLine(TextReportRenderer.renderSingle(result, command.json))
          .mapError(e => DetectionError.InvalidInput(e.getMessage))
        val htmlEffect = writeHtmlReport(command.htmlOut) { (name, localPath) =>
          HtmlReportRenderer.renderSingle(result, name, localPath)
        }(command.source)
        printEffect *> htmlEffect
      }
      .as(ExitCode.success)

  private def runBatch(service: AIDetectionService, command: CliArgs.Command) =
    val rootPathEffect = command.source match
      case RepositorySource.Local(p) => ZIO.succeed(p)
      case _                         => ZIO.fail(DetectionError.InvalidInput("batch mode requires local path"))

    rootPathEffect.flatMap { rootPath =>
      val subdirs = {
        submissionDirs(rootPath)
      }

      ZIO
        .foreach(subdirs) { subdir =>
          service
            .analyze(RepositorySource.Local(subdir))
            .map(result => Some((subdir.getFileName.toString, result)))
            .catchAll { error =>
              Console
                .printLineError(s"Skipping ${subdir.getFileName}: ${error.message}")
                .mapError(e => DetectionError.InvalidInput(e.getMessage))
                .as(None)
            }
        }
        .map(_.flatten)
        .flatMap { results =>
          val printEffect =
            if command.json then Console.printLine(TextReportRenderer.renderBatchJson(results))
            else Console.printLine(TextReportRenderer.renderBatchText(results))

          val htmlEffect = command.htmlOut match
            case None => ZIO.unit
            case Some(pathStr) =>
              ZIO
                .attempt {
                  val outPath = resolveHtmlPath(pathStr)
                  Files.writeString(outPath, HtmlReportRenderer.renderBatch(results, rootPath))
                  outPath
                }
                .flatMap(openReport)

          (printEffect *> htmlEffect)
            .mapError(e => DetectionError.InvalidInput(s"Failed to write output: ${e.getMessage}"))
        }
        .as(ExitCode.success)
    }

  // Работы студентов: видимые подпапки, в которых есть Scala-код (.git, .idea, target и т.п. пропускаются)
  private[blindjudge] def submissionDirs(root: Path): Vector[Path] =
    val stream = Files.list(root)
    try
      stream
        .iterator()
        .asScala
        .filter(p => Files.isDirectory(p) && !p.getFileName.toString.startsWith(".") && hasScalaFiles(p))
        .toVector
        .sortBy(_.getFileName.toString)
    finally stream.close()

  private def hasScalaFiles(dir: Path): Boolean =
    try
      val stream = Files.walk(dir, 10)
      try stream.anyMatch(p => p.toString.endsWith(".scala"))
      finally stream.close()
    catch case _: Exception => false

  private def writeHtmlReport(htmlOut: Option[String])(render: (String, Option[Path]) => String)(
      source: RepositorySource
  ): ZIO[Any, DetectionError, Unit] =
    htmlOut match
      case None => ZIO.unit
      case Some(pathStr) =>
        ZIO
          .attempt {
            val outPath = resolveHtmlPath(pathStr)
            val (name, localPath) = source match
              case RepositorySource.Local(p)    => (p.getFileName.toString, Some(p))
              case RepositorySource.GitHub(url) => (url.toString.split("/").lastOption.getOrElse("repo"), None)
            Files.writeString(outPath, render(name, localPath))
            outPath
          }
          .flatMap(openReport)
          .mapError(e => DetectionError.InvalidInput(s"Failed to write HTML report: ${e.getMessage}"))

  private def resolveHtmlPath(pathStr: String): Path =
    if pathStr.isEmpty then
      val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm"))
      Path.of(s"report_$ts.html")
    else Path.of(pathStr)

  private def openReport(outPath: Path): ZIO[Any, Throwable, Unit] =
    val abs = outPath.toAbsolutePath
    Console.printLine(s"Report saved: $abs") *>
      ZIO.attempt {
        if Desktop.isDesktopSupported then Desktop.getDesktop.open(abs.toFile)
      }.ignore
