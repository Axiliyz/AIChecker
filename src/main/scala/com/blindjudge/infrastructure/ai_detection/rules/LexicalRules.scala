package com.blindjudge.infrastructure.ai_detection.rules

import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.TreeTraversal
import scala.meta.Defn
import scala.meta.Pat
import zio.UIO
import zio.ZIO

// AI models tend to precede every method with a short // comment explaining what it does.
// Humans comment selectively. If ≥65% of methods in a file have a // comment on the line
// immediately above them, that is a strong AI signal.
object CommentPerMethodRule extends MarkerRule:
  override def perFileApplicable: Boolean = true
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.3", "Comment before every method", DetectionLevel.Lexical, 0.80)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      // (ratio, methodCount, filePath) for each file with ≥4 methods
      val fileStats = context.parsedFiles.flatMap { file =>
        val commentLineNos = file.commentLines.map(_._1).toSet
        file.tree.toVector.flatMap { tree =>
          val methods = TreeTraversal.collect(tree) { case d: Defn.Def => d }
          Option.when(methods.size >= 4) {
            // definition.pos.startLine is 0-indexed; the preceding 1-indexed line equals startLine
            val commented = methods.count(d => commentLineNos.contains(d.pos.startLine))
            val ratio     = commented.toDouble / methods.size.toDouble
            (ratio, methods.size, file.file.relativePath)
          }
        }
      }

      val probability =
        if fileStats.isEmpty then 0.0
        else
          val maxRatio = fileStats.map(_._1).max
          MarkerRule.clamp((maxRatio - 0.60) / 0.40)

      val evidence = fileStats
        .filter(_._1 >= 0.65)
        .map { case (ratio, count, path) =>
          s"$path: ${"%.0f".format(ratio * 100)}% of $count methods have // comment above"
        }

      MarkerRule.triggered(definition, probability, evidence)
    }

object SectionDelimiterRule extends MarkerRule:
  override def perFileApplicable: Boolean = true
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
  override def perFileApplicable: Boolean = true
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
  override def perFileApplicable: Boolean = true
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

// AI tends to place a short descriptive // comment at the very top of each file
// ("// ADT: ответы", "// Парс вопросов", etc.).  Student code almost never does this.
// Fires when ≥3 files exist and ≥50% of them start with a // comment on line 1.
object FileHeaderCommentRule extends MarkerRule:
  override def perFileApplicable: Boolean = true
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.6", "Descriptive file-header comments", DetectionLevel.Lexical, 0.65)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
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
      val evidence = filesWithHeader.take(5).map { f =>
        s"${f.relativePath}: ${f.lines.headOption.getOrElse("").trim}"
      }.toVector
      MarkerRule.triggered(definition, probability, evidence)
    }

object TotalSuffixPatternRule extends MarkerRule:
  override def perFileApplicable: Boolean = true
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
        RuleEvaluation(definition, MarkerRule.clamp(ratio), evidence)
      }
    }

// AI aligns variable declarations with trailing comments at the same column,
// creating visual tables: `val n  = m1.length    // число строк`. Humans rarely
// align comments this way. Fires when ≥4 lines have code followed by 3+ spaces + //.
object AlignedTrailingCommentRule extends MarkerRule:
  override def perFileApplicable: Boolean = true
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.8", "Aligned trailing comments on value declarations", DetectionLevel.Lexical, 0.65)

  private val Pattern = raw"^\s*\S.*\s{3,}//.*".r

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val matches = for
        file <- context.snapshot.scalaFiles
        (line, index) <- file.lines.zipWithIndex
        if Pattern.matches(line)
      yield s"${file.relativePath}:${index + 1} ${line.trim.take(80)}"

      MarkerRule.triggered(definition, if matches.size >= 4 then math.min(1.0, matches.size.toDouble / 6.0) else 0.0, matches.take(6))
    }

// AI generates step-by-step narrative comments inside method bodies — one comment
// per statement explaining the trivially obvious. Human code is sparse with comments.
// High absolute count of standalone // comment lines is a strong AI signal.
object NarrativeCommentDensityRule extends MarkerRule:
  override def perFileApplicable: Boolean = true
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.9", "High density of narrative inline comments", DetectionLevel.Lexical, 0.55)

  private val StandaloneComment = raw"^\s*//\s*\S.*".r

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val count = context.snapshot.scalaFiles.flatMap(_.lines).count(StandaloneComment.matches)
      val probability = if count >= 10 then math.min(1.0, count.toDouble / 14.0) else 0.0
      MarkerRule.triggered(definition, probability, Vector(s"standaloneCommentLines=$count"))
    }

// Java-style UPPER_CASE constant names (MIN_SUGAR, MAX_PRICE, DEFAULT_VALUE).
// Idiomatic Scala uses camelCase for vals. AI trained on Java/mixed corpora
// frequently generates SCREAMING_SNAKE_CASE constants which students never write.
object UpperCaseConstantRule extends MarkerRule:
  override def perFileApplicable: Boolean = true
  override val definition: MarkerDefinition =
    MarkerDefinition("M-0.7", "Java-style UPPER_CASE constant names", DetectionLevel.Lexical, 0.60)

  private val UpperCasePattern = "^[A-Z][A-Z0-9_]{2,}$".r

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val matches = for
        file <- context.parsedFiles
        tree <- file.tree.toVector
        hit <- TreeTraversal.collect(tree) {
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
        }.flatten
      yield hit

      Option.when(matches.size >= 3) {
        RuleEvaluation(definition, MarkerRule.clamp(matches.size.toDouble / 5.0), matches.take(6))
      }
    }
