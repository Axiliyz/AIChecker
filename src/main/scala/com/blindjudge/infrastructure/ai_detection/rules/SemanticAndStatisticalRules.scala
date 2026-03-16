package com.blindjudge.infrastructure.ai_detection.rules

import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.TreeTraversal
import java.time.Duration
import scala.meta.Term
import zio.UIO
import zio.ZIO

object ForkWithoutSupervisionRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-3.3", "ZIO fork without join/await supervision", DetectionLevel.Structural, 0.90)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val fileSummaries = context.parsedFiles.flatMap { file =>
        file.tree.toVector.flatMap { tree =>
          val forkCount = TreeTraversal.collect(tree) {
            case selection: Term.Select if selection.name.value == "fork" => selection
          }.size
          val joinLikeCount = TreeTraversal.collect(tree) {
            case selection: Term.Select
                if Set("join", "await", "interrupt", "inheritAll").contains(selection.name.value) =>
              selection
          }.size
          Option.when(forkCount > joinLikeCount) {
            s"${file.file.relativePath}: forks=$forkCount supervision=$joinLikeCount"
          }
        }
      }

      val probability =
        if fileSummaries.isEmpty then 0.0
        else MarkerRule.clamp(fileSummaries.size.toDouble / math.max(1, context.parsedFiles.size).toDouble + 0.2)

      MarkerRule.triggered(definition, probability, fileSummaries.take(5))
    }

object EnvConfigWithApplicationConfRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-3.4", "Reads environment directly despite application.conf", DetectionLevel.Semantic, 0.65)

  private val Pattern = raw".*(sys\.env\.getOrElse|System\.getenv).*".r

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val matches =
        if !context.snapshot.hasApplicationConf then Vector.empty
        else
          for
            file <- context.snapshot.scalaFiles
            if !file.relativePath.contains("/test/")
            (line, index) <- file.lines.zipWithIndex
            if Pattern.matches(line)
          yield s"${file.relativePath}:${index + 1} ${line.trim}"

      MarkerRule.triggered(definition, matches.size.toDouble / 3.0, matches.take(5))
    }

object GitTemporalCoherenceRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-4.4", "Suspiciously compressed git history", DetectionLevel.Statistical, 1.0)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val probability = context.snapshot.gitMetadata.flatMap { metadata =>
        for
          first <- metadata.firstCommitAt
          last <- metadata.lastCommitAt
        yield
          val spanHours = Duration.between(first, last).toHours.abs
          if metadata.commitCount <= 3 && spanHours <= 24 then 0.95
          else if metadata.commitCount <= 7 && spanHours <= 72 then 0.65
          else 0.0
      }.getOrElse(0.0)

      val evidence = context.snapshot.gitMetadata.toVector.map { metadata =>
        s"commits=${metadata.commitCount}, authors=${metadata.distinctAuthors}, first=${metadata.firstCommitAt}, last=${metadata.lastCommitAt}"
      }

      MarkerRule.triggered(definition, probability, evidence)
    }

object IdentifierEntropyRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-4.3", "High identifier entropy", DetectionLevel.Statistical, 0.40)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val subtokens = context.parsedFiles
        .flatMap(_.identifiers)
        .filter(name => name.length >= 3 && name.forall(_.isLetterOrDigit))
        .flatMap(splitIdentifier)
      val entropy =
        if subtokens.isEmpty then 0.0
        else shannonEntropy(subtokens)
      val probability =
        if subtokens.size < 40 then 0.0
        else if entropy > 4.10 then MarkerRule.clamp((entropy - 4.10) / 1.6) else 0.0
      val evidence =
        if subtokens.isEmpty then Vector.empty
        else Vector(s"identifierEntropy=${"%.2f".format(entropy)}", s"tokenCount=${subtokens.size}")
      MarkerRule.triggered(definition, probability, evidence)
    }

  private def splitIdentifier(identifier: String): Vector[String] =
    identifier
      .replaceAll("([a-z0-9])([A-Z])", "$1 $2")
      .replace('_', ' ')
      .split("\\s+")
      .toVector
      .map(_.toLowerCase)
      .filter(_.length >= 2)

  private def shannonEntropy(tokens: Vector[String]): Double =
    val frequencies = tokens.groupBy(identity).view.mapValues(_.size.toDouble / tokens.size.toDouble).values
    -frequencies.map(probability => probability * math.log(probability) / math.log(2.0)).sum

object FileSizeDispersionRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-2.5", "Low dispersion in Scala file sizes", DetectionLevel.Structural, 0.45)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val lengths = context.snapshot.scalaFiles.map(_.lines.size)
      val probability =
        if lengths.size < 4 then 0.0
        else
          val mean = lengths.sum.toDouble / lengths.size.toDouble
          val variance = lengths.map(length => math.pow(length - mean, 2)).sum / lengths.size.toDouble
          val cv = math.sqrt(variance) / mean
          if cv < 0.55 then MarkerRule.clamp((0.55 - cv) / 0.55 + 0.2) else 0.0
      MarkerRule.triggered(definition, probability, Vector(s"fileSizes=${lengths.sorted.mkString("[", ", ", "]")}"))
    }

object RuleCatalog:
  val all: Vector[MarkerRule] = Vector(
    SectionDelimiterRule,
    DisclaimerCommentRule,
    PlaceholderValueRule,
    TotalSuffixPatternRule,
    ExplicitLambdaRule,
    Scala2SyntaxRule,
    ExcessiveTypeAnnotationsRule,
    MethodLengthVarianceRule,
    ForkWithoutSupervisionRule,
    EnvConfigWithApplicationConfRule,
    IdentifierEntropyRule,
    GitTemporalCoherenceRule,
    FileSizeDispersionRule
  )
