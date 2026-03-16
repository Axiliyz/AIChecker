package com.blindjudge

import com.blindjudge.application.service.AIDetectionService
import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.GitHubRepositoryUrl
import com.blindjudge.domain.model.RepositorySource
import com.blindjudge.infrastructure.ai_detection.JsonCodecs.given
import com.blindjudge.infrastructure.ai_detection.analysis.ScalaMetaAnalyzer
import com.blindjudge.infrastructure.ai_detection.git.GitMetadataReader
import com.blindjudge.infrastructure.ai_detection.git.RepositoryMaterializer
import com.blindjudge.infrastructure.ai_detection.git.RepositorySnapshotLoader
import com.blindjudge.infrastructure.ai_detection.rules.RuleCatalog
import com.blindjudge.infrastructure.config.AppConfig
import java.nio.file.Path
import zio.Console
import zio.ExitCode
import zio.ZIO
import zio.ZIOAppDefault
import zio.json.*

object Boot extends ZIOAppDefault:
  private val config = AppConfig.load

  private val service =
    new AIDetectionService(
      repositoryMaterializer = new RepositoryMaterializer(config),
      snapshotLoader = new RepositorySnapshotLoader(config.analysis, new GitMetadataReader),
      scalaMetaAnalyzer = new ScalaMetaAnalyzer(config.analysis),
      rules = RuleCatalog.all,
      config = config
    )

  override def run =
    getArgs.map(_.toList).flatMap { args =>
      CliArgs.parse(args) match
        case Left(message) =>
          Console.printLineError(message + System.lineSeparator() + CliArgs.usage).orDie.as(ExitCode.failure)
        case Right(command) =>
          service
            .analyze(command.source)
            .flatMap(result => Console.printLine(renderOutput(result, command.json)).orDie)
            .as(ExitCode.success)
            .catchAll(error => Console.printLineError(renderError(error)).orDie.as(ExitCode.failure))
    }

  private def renderOutput(result: AIDetectionResult, asJson: Boolean): String =
    if asJson then result.toJsonPretty
    else
      val markers =
        if result.markers.isEmpty then "  - none"
        else result.markers.take(10).map(marker => s"  - ${marker.id}: ${marker.evidence}").mkString(System.lineSeparator())
      s"""AI score: ${(result.overallScore * 100).round}%
         |Confidence: ${(result.confidence * 100).round}%
         |Likely model: ${result.mostLikelyModel.getOrElse("unknown")}
         |Explanation: ${result.explanation}
         |Level scores: ${result.levelScores.toSeq.sortBy(_._1).map { case (level, score) => s"$level=${"%.2f".format(score)}" }.mkString(", ")}
         |Markers:
         |$markers""".stripMargin

  private def renderError(error: DetectionError): String =
    s"Analysis failed: ${error.message}"

object CliArgs:
  final case class Command(source: RepositorySource, json: Boolean)

  val usage: String =
    """Usage:
      |  sbt "run --repo-url https://github.com/owner/repo"
      |  sbt "run --local-path C:/path/to/repo --json"
      |Options:
      |  --repo-url <https://github.com/owner/repo>
      |  --local-path <path>
      |  --json""".stripMargin

  def parse(args: List[String]): Either[String, Command] =
    val json = args.contains("--json")
    val withoutJson = args.filterNot(_ == "--json")

    withoutJson match
      case url :: Nil if url.startsWith("https://github.com/") =>
        GitHubRepositoryUrl.fromString(url).map(validated => Command(RepositorySource.GitHub(validated), json))
      case "--repo-url" :: url :: Nil =>
        GitHubRepositoryUrl.fromString(url).map(validated => Command(RepositorySource.GitHub(validated), json))
      case "--local-path" :: path :: Nil =>
        Right(Command(RepositorySource.Local(Path.of(path)), json))
      case _ =>
        Left("Unable to parse command line arguments.")
