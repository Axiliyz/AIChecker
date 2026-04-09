package com.blindjudge.infrastructure.ai_detection.analysis

import com.blindjudge.domain.model.RepositorySnapshot
import com.blindjudge.infrastructure.config.AnalysisConfig
import scala.meta.*
import scala.meta.Name
import scala.meta.Parsed
import scala.meta.dialects
import scala.meta.parsers.Parsed.Error
import zio.UIO
import zio.ZIO

final class ScalaMetaAnalyzer(config: AnalysisConfig):
  def buildContext(snapshot: RepositorySnapshot): UIO[AnalysisContext] =
    ZIO.foreachPar(snapshot.scalaFiles)(file => ZIO.succeed(parseFile(file))).withParallelism(config.parallelism).map(files =>
      AnalysisContext(snapshot, files)
    )

  private def parseFile(file: com.blindjudge.domain.model.SourceFile): ParsedScalaFile =
    val dialect = if file.relativePath.endsWith(".sc") then dialects.Scala3.withAllowToplevelTerms(true) else dialects.Scala3
    dialect(file.lines.mkString("\n")).parse[Source] match
      case Parsed.Success(parsedTree: Source) =>
        ParsedScalaFile(
          file = file,
          tree = Some(parsedTree),
          parseError = None,
          identifiers = TreeTraversal.collect(parsedTree) { case name: Name => name.value }.filter(_.nonEmpty),
          commentLines = file.lines.zipWithIndex.collect {
            case (line, index) if line.trim.startsWith("//") => (index + 1, line.trim)
          }
        )
      case error: Error =>
        ParsedScalaFile(
          file = file,
          tree = None,
          parseError = Some(error.message),
          identifiers = Vector.empty,
          commentLines = file.lines.zipWithIndex.collect {
            case (line, index) if line.trim.startsWith("//") => (index + 1, line.trim)
          }
        )
