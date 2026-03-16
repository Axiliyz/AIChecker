package com.blindjudge.infrastructure.ai_detection.rules

import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.TreeTraversal
import scala.meta.Defn
import scala.meta.Pat
import zio.UIO
import zio.ZIO

object SectionDelimiterRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.1", "Section delimiters in comments", DetectionLevel.Lexical, 0.95)

  private val Pattern = raw"^\s*//\s*[=\-]{3,}.*[=\-]{3,}\s*$$".r

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val matches = for
        file <- context.parsedFiles
        (lineNo, line) <- file.commentLines
        if Pattern.matches(line)
      yield s"${file.file.relativePath}:$lineNo $line"

      MarkerRule.triggered(definition, matches.size.toDouble / 3.0, matches.take(5))
    }

object DisclaimerCommentRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.2", "Disclaimer or TODO-heavy comments", DetectionLevel.Lexical, 0.70)

  private val Pattern = raw"(?i).*\b(note:|todo:|wip|in production|should be replaced|needs to be)\b.*".r

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val matches = for
        file <- context.parsedFiles
        (lineNo, line) <- file.commentLines
        if Pattern.matches(line)
      yield s"${file.file.relativePath}:$lineNo $line"

      MarkerRule.triggered(definition, matches.size.toDouble / 4.0, matches.take(5))
    }

object PlaceholderValueRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.4", "Placeholder values and fake endpoints", DetectionLevel.Lexical, 0.55)

  private val Pattern = raw"(?i).*(example\.com|example\.org|localhost:8080|your_[a-z_]+_here|placeholder).*".r

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val matches = for
        file <- context.snapshot.scalaFiles
        (line, index) <- file.lines.zipWithIndex
        if Pattern.matches(line)
      yield s"${file.relativePath}:${index + 1} ${line.trim}"

      MarkerRule.triggered(definition, matches.size.toDouble / 3.0, matches.take(5))
    }

object TotalSuffixPatternRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.5", "Total suffix pattern naming", DetectionLevel.Lexical, 0.50)

  private val SuspiciousSuffixes = Vector("Opt", "Ref", "Live", "Cmd", "Req", "Resp", "Port", "Adapter")

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val names = context.parsedFiles.flatMap(_.tree.toVector).flatMap { tree =>
        TreeTraversal.collect(tree) {
          case value: Defn.Val  => value.pats.collect { case Pat.Var(name) => name.value }
          case value: Defn.Var  => value.pats.collect { case Pat.Var(name) => name.value }
          case value: Defn.Def  => List(value.name.value)
          case value: Defn.Class => List(value.name.value)
          case value: Defn.Trait => List(value.name.value)
          case value: Defn.Object => List(value.name.value)
        }.flatten
      }
      val suspicious = names.filter(name => SuspiciousSuffixes.exists(name.endsWith))
      val ratio =
        if names.isEmpty then 0.0
        else suspicious.size.toDouble / names.size.toDouble
      val evidence = suspicious.groupBy(identity).toVector.sortBy { case (_, values) => -values.size }.take(5).map {
        case (name, values) => s"$name x${values.size}"
      }
      Option.when(names.size >= 6 && ratio >= 0.60) {
        RuleEvaluation(definition, MarkerRule.clamp(ratio), evidence, Map.empty)
      }
    }
