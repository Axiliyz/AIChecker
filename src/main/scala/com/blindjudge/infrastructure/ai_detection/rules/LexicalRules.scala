package com.blindjudge.infrastructure.ai_detection.rules

import cats.syntax.foldable.*
import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.domain.model.MarkerDefinition
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.TreeTraversal
import scala.meta.Defn
import scala.meta.Pat

object CommentPerMethodRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.3", "Comment before every method", DetectionLevel.Lexical, 0.80)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val fileStats = context.parsedFiles.flatMap { file =>
      val commentLineNos = file.commentLines.map(_._1).toSet
      file.tree.toVector.flatMap { tree =>
        val methods = TreeTraversal.collect(tree) { case d: Defn.Def => d }
        Option.when(methods.size >= 4) {
          val commented = methods.count(d => commentLineNos.contains(d.pos.startLine))
          val ratio = commented.toDouble / methods.size.toDouble
          (ratio, methods.size, file.file.relativePath)
        }
      }
    }
    val probability =
      if fileStats.isEmpty then 0.0
      else MarkerRule.clamp((fileStats.map(_._1).max - 0.60) / 0.40)
    val evidence = fileStats
      .filter(_._1 >= 0.65)
      .map { case (ratio, count, path) =>
        s"$path: ${"%.0f".format(ratio * 100)}% of $count methods have // comment above"
      }
    for
      _ <- MarkerRule.guard(probability > 0.0 && evidence.nonEmpty)
      _ <- evidence.traverse_(MarkerRule.tell)
    yield probability

object SectionDelimiterRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.1", "Section delimiters in comments", DetectionLevel.Lexical, 0.95)

  private val Pattern = raw"^\s*//\s*[=\-]{3,}.*[=\-]{3,}\s*$$".r

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.parsedFiles
      (lineNo, line) <- file.commentLines
      if Pattern.matches(line)
    yield s"${file.file.relativePath}:$lineNo $line"
    for
      _ <- MarkerRule.guard(matches.nonEmpty)
      _ <- matches.take(5).traverse_(MarkerRule.tell)
    yield MarkerRule.clamp(matches.size.toDouble / 3.0)

object DisclaimerCommentRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.2", "Disclaimer or TODO-heavy comments", DetectionLevel.Lexical, 0.70)

  private val Pattern = raw"(?i).*\b(note:|todo:|wip|in production|should be replaced|needs to be)\b.*".r

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.parsedFiles
      (lineNo, line) <- file.commentLines
      if Pattern.matches(line)
    yield s"${file.file.relativePath}:$lineNo $line"
    for
      _ <- MarkerRule.guard(matches.nonEmpty)
      _ <- matches.take(5).traverse_(MarkerRule.tell)
    yield MarkerRule.clamp(matches.size.toDouble / 4.0)

object PlaceholderValueRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.4", "Placeholder values and fake endpoints", DetectionLevel.Lexical, 0.55)

  private val Pattern = raw"(?i).*(example\.com|example\.org|localhost:8080|your_[a-z_]+_here|placeholder).*".r

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.snapshot.scalaFiles
      (line, index) <- file.lines.zipWithIndex
      if Pattern.matches(line)
    yield s"${file.relativePath}:${index + 1} ${line.trim}"
    for
      _ <- MarkerRule.guard(matches.nonEmpty)
      _ <- matches.take(5).traverse_(MarkerRule.tell)
    yield MarkerRule.clamp(matches.size.toDouble / 3.0)

object FileHeaderCommentRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.6", "Descriptive file-header comments", DetectionLevel.Lexical, 0.65)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val files = context.snapshot.scalaFiles.filterNot(_.relativePath.contains("/test/"))
    val filesWithHeader = files.filter { file =>
      file.lines.headOption.exists(line => line.trim.startsWith("//") && line.trim.length > 2)
    }
    val ratio =
      if files.isEmpty then 0.0
      else filesWithHeader.size.toDouble / files.size.toDouble
    val probability =
      if files.size < 3 || ratio < 0.40 then 0.0
      else MarkerRule.clamp((ratio - 0.30) / 0.70)
    val evidence = filesWithHeader
      .take(5)
      .map { f =>
        s"${f.relativePath}: ${f.lines.headOption.getOrElse("").trim}"
      }
      .toVector
    for
      _ <- MarkerRule.guard(probability > 0.0 && evidence.nonEmpty)
      _ <- evidence.traverse_(MarkerRule.tell)
    yield probability

object TotalSuffixPatternRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.5", "Total suffix pattern naming", DetectionLevel.Lexical, 0.50)

  private val SuspiciousSuffixes = Vector("Opt", "Ref", "Live", "Cmd", "Req", "Resp", "Port", "Adapter")

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val names = context.parsedFiles.flatMap(_.tree.toVector).flatMap { tree =>
      TreeTraversal
        .collect(tree) {
          case value: Defn.Val    => value.pats.collect { case Pat.Var(name) => name.value }
          case value: Defn.Var    => value.pats.collect { case Pat.Var(name) => name.value }
          case value: Defn.Def    => List(value.name.value)
          case value: Defn.Class  => List(value.name.value)
          case value: Defn.Trait  => List(value.name.value)
          case value: Defn.Object => List(value.name.value)
        }
        .flatten
    }
    val suspicious = names.filter(name => SuspiciousSuffixes.exists(name.endsWith))
    val ratio =
      if names.isEmpty then 0.0
      else suspicious.size.toDouble / names.size.toDouble
    val evidence = suspicious.groupBy(identity).toVector.sortBy { case (_, values) => -values.size }.take(5).map {
      case (name, values) => s"$name x${values.size}"
    }
    for
      _ <- MarkerRule.guard(names.size >= 6 && ratio >= 0.60)
      _ <- evidence.traverse_(MarkerRule.tell)
    yield MarkerRule.clamp(ratio)

object AlignedTrailingCommentRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.8", "Aligned trailing comments on value declarations", DetectionLevel.Lexical, 0.65)

  private val Pattern = raw"^\s*\S.*\s{3,}//.*".r

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.snapshot.scalaFiles
      (line, index) <- file.lines.zipWithIndex
      if Pattern.matches(line)
    yield s"${file.relativePath}:${index + 1} ${line.trim.take(80)}"
    val probability = if matches.size >= 4 then math.min(1.0, matches.size.toDouble / 6.0) else 0.0
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- matches.take(6).traverse_(MarkerRule.tell)
    yield probability

object NarrativeCommentDensityRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.9", "High density of narrative inline comments", DetectionLevel.Lexical, 0.55)

  private val StandaloneComment = raw"^\s*//\s*\S.*".r

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val count = context.snapshot.scalaFiles.flatMap(_.lines).count(StandaloneComment.matches)
    val probability = if count >= 10 then math.min(1.0, count.toDouble / 14.0) else 0.0
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- MarkerRule.tell(s"standaloneCommentLines=$count")
    yield probability

object UpperCaseConstantRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.7", "Java-style UPPER_CASE constant names", DetectionLevel.Lexical, 0.60)

  private val UpperCasePattern = "^[A-Z][A-Z0-9_]{2,}$".r

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.parsedFiles
      tree <- file.tree.toVector
      hit <- TreeTraversal
        .collect(tree) {
          case v: Defn.Val =>
            v.pats.collect {
              case Pat.Var(name) if UpperCasePattern.matches(name.value) =>
                s"${file.file.relativePath}:${v.pos.startLine + 1} val ${name.value}"
            }
          case v: Defn.Var =>
            v.pats.collect {
              case Pat.Var(name) if UpperCasePattern.matches(name.value) =>
                s"${file.file.relativePath}:${v.pos.startLine + 1} var ${name.value}"
            }
        }
        .flatten
    yield hit
    for
      _ <- MarkerRule.guard(matches.size >= 3)
      _ <- matches.take(6).traverse_(MarkerRule.tell)
    yield MarkerRule.clamp(matches.size.toDouble / 5.0)
