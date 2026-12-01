package com.blindjudge.infrastructure.ai_detection.analysis

import com.blindjudge.domain.model.RepositorySnapshot
import com.blindjudge.domain.config.AnalysisConfig
import scala.meta.*
import scala.meta.parsers.Parsed.Error
import zio.UIO
import zio.ZIO

final class ScalaMetaAnalyzer(config: AnalysisConfig):
  def buildContext(snapshot: RepositorySnapshot): UIO[AnalysisContext] =
    ZIO.foreachPar(snapshot.scalaFiles)(file => ZIO.succeed(parseFile(file))).withParallelism(config.parallelism).map {
      files =>
        // Single-pass index: parent-type name → count of classes/objects that extend it.
        // Used by TraitImplementationRatioRule and DeadAbstractionRule to avoid repeated O(traits × files × nodes) traversals.
        val traitImplementations: Map[String, Int] =
          files
            .flatMap(_.tree.toVector)
            .flatMap { tree =>
              TreeTraversal
                .collect(tree) {
                  case c: Defn.Class =>
                    c.templ.inits.map(i => i.tpe.syntax.split("""[\[\(]""").head.trim.split('.').last)
                  case o: Defn.Object =>
                    o.templ.inits.map(i => i.tpe.syntax.split("""[\[\(]""").head.trim.split('.').last)
                }
                .flatten
            }
            .groupBy(identity)
            .view
            .mapValues(_.size)
            .toMap
        AnalysisContext(snapshot, files, traitImplementations)
    }

  private def parseFile(file: com.blindjudge.domain.model.SourceFile): ParsedScalaFile =
    val dialect =
      if file.relativePath.endsWith(".sc") then dialects.Scala3.withAllowToplevelTerms(true) else dialects.Scala3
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
