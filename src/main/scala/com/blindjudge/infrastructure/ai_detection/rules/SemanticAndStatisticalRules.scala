package com.blindjudge.infrastructure.ai_detection.rules

import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.TreeTraversal
import java.time.Duration
import scala.meta.Defn
import scala.meta.Mod
import scala.meta.Term
import scala.meta.prettyprinters.XtensionSyntax
import scala.util.matching.Regex
import zio.UIO
import zio.ZIO

object ForkWithoutSupervisionRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-3.3", "ZIO fork without join/await supervision", DetectionLevel.Semantic, 0.90)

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
        // Single commit is the norm for lab submissions — carries no AI signal.
        // The rule only fires when there IS a multi-commit history that looks
        // machine-generated (many commits crammed into minutes/hours).
        if metadata.commitCount <= 1 then Some(0.0)
        else
          for
            first <- metadata.firstCommitAt
            last  <- metadata.lastCommitAt
          yield
            val spanHours = Duration.between(first, last).toHours.abs
            if metadata.commitCount >= 4 && spanHours <= 1 then 0.90       // 4+ commits within 1h
            else if metadata.commitCount >= 2 && metadata.commitCount <= 6 && spanHours <= 24 then 0.55
            else if metadata.commitCount <= 10 && spanHours <= 72 then 0.30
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
        else if entropy > 4.60 then MarkerRule.clamp((entropy - 4.60) / 1.6) else 0.0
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
          if cv < 0.45 then MarkerRule.clamp((0.45 - cv) / 0.45 + 0.2) else 0.0
      MarkerRule.triggered(definition, probability, Vector(s"fileSizes=${lengths.sorted.mkString("[", ", ", "]")}"))
    }

// AI models routinely include the task signature inside a /* block comment */ at the
// top of the file using markdown code fences (```). Markdown syntax has no place in
// Scala source files — any triple-backtick line is a near-certain AI task stub.
object BlockCommentWithCodeRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-2.6", "Markdown code fence in block comment (AI task stub)", DetectionLevel.Structural, 0.85)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val matches = for
        file <- context.snapshot.scalaFiles
        (line, index) <- file.lines.zipWithIndex
        if line.contains("```")
      yield s"${file.relativePath}:${index + 1} ${line.trim.take(60)}"

      MarkerRule.triggered(definition, if matches.nonEmpty then 0.80 else 0.0, matches.take(5))
    }

// Cats and Scalaz are advanced FP libraries not part of the ZIO course curriculum.
// Students learning Scala + ZIO have no reason to independently use cats.data or
// scalaz — AI models trained on Scala open-source code do it automatically.
object FunctionalLibraryImportRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-3.1", "Non-curriculum FP library (cats/scalaz) import", DetectionLevel.Structural, 0.85)

  private val Pattern = raw"^\s*import\s+(cats|scalaz)\b.*".r

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val matches = for
        file <- context.snapshot.scalaFiles
        (line, index) <- file.lines.zipWithIndex
        if Pattern.matches(line)
      yield s"${file.relativePath}:${index + 1} ${line.trim}"

      MarkerRule.triggered(definition, if matches.nonEmpty then math.min(1.0, 0.60 + matches.size * 0.15) else 0.0, matches.take(5))
    }

// AI generates exactly two implementations per trait: a Live production impl and a
// Test/Stub impl. This 1:2 ratio is a distinctive structural fingerprint of
// AI-scaffolded ZIO service layers. Fires when ≥2 traits exist and ≥50% have exactly
// 2 implementing classes/objects.
object TraitImplementationRatioRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-2.1", "Trait-to-implementation 1:2 ratio (Live + Test pattern)", DetectionLevel.Structural, 0.70)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val traitNames = (for
        file <- context.parsedFiles
        tree <- file.tree.toVector
        name <- TreeTraversal.collect(tree) { case t: Defn.Trait => t.name.value }
      yield name).toSet

      val implCounts = traitNames.map { traitName =>
        val count = (for
          file <- context.parsedFiles
          tree <- file.tree.toVector
          n    <- TreeTraversal.collect(tree) {
            case c: Defn.Class  if c.templ.inits.exists(i => i.tpe.syntax.split("[\\[\\(]").head.trim.split('.').last == traitName) => 1
            case o: Defn.Object if o.templ.inits.exists(i => i.tpe.syntax.split("[\\[\\(]").head.trim.split('.').last == traitName) => 1
          }
        yield n).sum
        (traitName, count)
      }

      val traitsWithTwoImpls = implCounts.count(_._2 == 2)
      val ratio = if traitNames.isEmpty then 0.0 else traitsWithTwoImpls.toDouble / traitNames.size.toDouble
      val evidence = implCounts
        .filter(_._2 == 2)
        .take(5)
        .map { case (name, _) => s"$name: 2 implementations" }
        .toVector :+ s"traitsWithTwoImpls=$traitsWithTwoImpls/${traitNames.size}"

      MarkerRule.triggered(
        definition,
        if traitNames.size >= 2 && ratio >= 0.50 then MarkerRule.clamp(ratio - 0.10) else 0.0,
        evidence
      )
    }

// AI generates "complete" companion objects containing a ZLayer factory plus
// given/implicit instances — all in one place. Human students rarely produce
// all these elements together in a single companion object.
object CompanionObjectCompletenessRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-2.2", "Companion object completeness (ZLayer + given + factory)", DetectionLevel.Structural, 0.75)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val completeCompanions = for
        file <- context.parsedFiles
        tree <- file.tree.toVector
        obj  <- {
          val typeNames = TreeTraversal.collect(tree) {
            case t: Defn.Trait => t.name.value
            case c: Defn.Class => c.name.value
          }.toSet
          TreeTraversal.collect(tree) {
            case o: Defn.Object if typeNames.contains(o.name.value) => o
          }.filter { obj =>
            val content    = obj.templ.syntax
            val hasZLayer  = content.contains("ZLayer")
            val hasGiven   = content.contains("given ") || content.contains("implicit val") || content.contains("implicit def")
            val hasFactory = TreeTraversal.collect(obj.templ) {
              case d: Defn.Def if Set("apply", "make", "create").contains(d.name.value) => d
            }.nonEmpty || content.contains("ZLayer.fromFunction") || content.contains("ZLayer.make")
            hasZLayer && (hasGiven || hasFactory)
          }
        }
      yield s"${file.file.relativePath}: object ${obj.name.value}"

      MarkerRule.triggered(
        definition,
        if completeCompanions.size >= 2 then math.min(1.0, 0.50 + completeCompanions.size.toDouble * 0.15) else 0.0,
        completeCompanions.take(5)
      )
    }

// AI generates exhaustive sealed hierarchies but often fails to use all the subtypes
// it defines. A case class or object that appears on ≤1 source line is likely dead
// scaffolding that was never wired into the actual logic.
// Fires when ≥3 sealed subtypes exist and ≥30% appear on ≤1 source line.
object UnusedSealedSubtypesRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-2.4", "Unused sealed subtypes (generated scaffolding)", DetectionLevel.Structural, 0.65)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val sealedNames = (for
        file <- context.parsedFiles
        tree <- file.tree.toVector
        name <- TreeTraversal.collect(tree) {
          case t: Defn.Trait if t.mods.exists { case _: Mod.Sealed => true; case _ => false } => t.name.value
          case c: Defn.Class if c.mods.exists { case _: Mod.Sealed => true; case _ => false } => c.name.value
        }
      yield name).toSet

      val subtypes = (for
        file    <- context.parsedFiles
        tree    <- file.tree.toVector
        subtype <- TreeTraversal.collect(tree) {
          case c: Defn.Class
              if c.mods.exists { case _: Mod.Case => true; case _ => false } &&
                c.templ.inits.exists(i => sealedNames.contains(i.tpe.syntax.split("[\\[\\(]").head.trim.split('.').last)) =>
            c.name.value
          case o: Defn.Object
              if o.templ.inits.exists(i => sealedNames.contains(i.tpe.syntax.split("[\\[\\(]").head.trim.split('.').last)) =>
            o.name.value
        }
      yield subtype).distinct

      val allLines       = context.snapshot.scalaFiles.flatMap(_.lines)
      val unusedSubtypes = subtypes.filter(name => allLines.count(_.contains(name)) <= 1)
      val total          = subtypes.size
      val unusedCount    = unusedSubtypes.size
      val ratio          = if total == 0 then 0.0 else unusedCount.toDouble / total.toDouble

      MarkerRule.triggered(
        definition,
        if total >= 3 && ratio >= 0.30 then MarkerRule.clamp(ratio) else 0.0,
        unusedSubtypes.take(5).map(name => s"unused sealed subtype: $name") :+
          s"unusedCount=$unusedCount/$total"
      )
    }

// AI generates a trait + one concrete implementation but never uses the trait as a type
// anywhere in business logic — all call sites reference the concrete class directly.
// The trait exists only as a ZLayer seam, never as a polymorphic type.
// Fires when ≥2 such "wired-but-dead" traits are found.
object DeadAbstractionRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-2.3", "Dead trait abstraction (wired via ZLayer, never used as type)", DetectionLevel.Structural, 0.75)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val traitNames = (for
        file <- context.parsedFiles
        tree <- file.tree.toVector
        name <- TreeTraversal.collect(tree) { case t: Defn.Trait => t.name.value }
      yield name).toSet

      val allLines = context.snapshot.scalaFiles.flatMap(_.lines)

      val deadTraits = traitNames.filter { name =>
        // Count lines where the trait name appears (as a whole word) but is NOT:
        //   - its own trait definition line
        //   - an extends/with clause (i.e., implementation declarations)
        //   - a ZLayer / fromFunction wiring expression
        //   - a comment
        val nameRegex = s"\\b${Regex.quote(name)}\\b".r
        val businessUsages = allLines.count { line =>
          val t = line.trim
          // Strip inline comments so "foo: LiveImpl, // not TraitName" doesn't count
          val codeOnly = t.replaceAll("//.*$", "").trim
          nameRegex.findFirstIn(codeOnly).isDefined &&
          !t.matches(s"(sealed\\s+|abstract\\s+)*trait\\s+$name.*") &&
          !codeOnly.contains(s"extends $name") &&
          !codeOnly.contains(s"with $name") &&
          !codeOnly.contains("ZLayer") &&
          !codeOnly.contains("fromFunction") &&
          !codeOnly.contains("make[") &&
          !t.startsWith("//")
        }

        // Require at least one concrete implementation so we don't flag empty/helper traits
        val implCount = (for
          file <- context.parsedFiles
          tree <- file.tree.toVector
          n    <- TreeTraversal.collect(tree) {
            case c: Defn.Class  if c.templ.inits.exists(i => i.tpe.syntax.split("[\\[\\(]").head.trim.split('.').last == name) => 1
            case o: Defn.Object if o.templ.inits.exists(i => i.tpe.syntax.split("[\\[\\(]").head.trim.split('.').last == name) => 1
          }
        yield n).sum

        businessUsages == 0 && implCount >= 1
      }

      MarkerRule.triggered(
        definition,
        if deadTraits.size >= 2 then math.min(1.0, 0.50 + deadTraits.size * 0.15) else 0.0,
        deadTraits.take(6).toVector.map(n => s"trait $n: has impl but never referenced as a type outside ZLayer")
      )
    }

// AI defensively generates a JsonEncoder[T] + JsonDecoder[T] pair for every domain type,
// even when the project only ever decodes (incoming requests) or only ever encodes
// (outgoing responses). The unused direction is dead scaffolding.
// Fires when ≥2 types have both a given encoder and decoder defined,
// AND one serialisation direction (toJson / fromJson) is never called anywhere.
object SymmetricCodecRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-3.2", "Symmetric JSON codec pair with one unused direction", DetectionLevel.Semantic, 0.65)

  private val DecoderPat = raw"given\s+(?:\w+\s*:\s*)?JsonDecoder\[(\w+)\].*".r
  private val EncoderPat = raw"given\s+(?:\w+\s*:\s*)?JsonEncoder\[(\w+)\].*".r

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val allLines = context.snapshot.scalaFiles.flatMap(_.lines)

      val decoderTypes = allLines.flatMap { case DecoderPat(t) => Some(t); case _ => None }.toSet
      val encoderTypes = allLines.flatMap { case EncoderPat(t) => Some(t); case _ => None }.toSet
      val bothTypes    = decoderTypes.intersect(encoderTypes)

      if bothTypes.size < 2 then None
      else
        val hasAnyToJson   = allLines.exists(l => l.contains(".toJson") || l.contains("toJsonAST"))
        val hasAnyFromJson = allLines.exists(l => l.contains(".fromJson") || l.contains("fromJsonAST") || l.contains(".fromJson"))

        // Per-type check: is this specific type ever seen near the serialisation call?
        val unusedEncoderTypes =
          if hasAnyToJson then
            bothTypes.filter(t => !allLines.exists(l => l.contains(t) && l.contains(".toJson")))
          else bothTypes

        val unusedDecoderTypes =
          if hasAnyFromJson then
            bothTypes.filter(t => !allLines.exists(l => l.contains(t) && l.contains(".fromJson")))
          else bothTypes

        val unusedBoth = unusedEncoderTypes ++ unusedDecoderTypes

        if unusedBoth.isEmpty then None
        else
          val evidence =
            unusedEncoderTypes.take(3).map(t => s"$t: JsonEncoder defined but .toJson never called for it").toVector ++
            unusedDecoderTypes.take(3).map(t => s"$t: JsonDecoder defined but .fromJson never called for it").toVector
          MarkerRule.triggered(definition, math.min(1.0, 0.40 + unusedBoth.size * 0.10), evidence)
    }

object RuleCatalog:
  val all: Vector[MarkerRule] = Vector(
    SectionDelimiterRule,
    DisclaimerCommentRule,
    CommentPerMethodRule,
    FileHeaderCommentRule,
    PlaceholderValueRule,
    TotalSuffixPatternRule,
    AlignedTrailingCommentRule,
    NarrativeCommentDensityRule,
    ExplicitLambdaRule,
    ForComprehensionCommentRule,
    ExhaustiveMatchEverywhereRule,
    Scala2SyntaxRule,
    Scala2MainMethodRule,
    IfParenthesisStyleRule,
    ReturnStatementRule,
    FinalOverrideRule,
    ThrowNewExceptionRule,
    ExcessiveTypeAnnotationsRule,
    MethodLengthVarianceRule,
    ForkWithoutSupervisionRule,
    EnvConfigWithApplicationConfRule,
    BlockCommentWithCodeRule,
    FunctionalLibraryImportRule,
    DeadAbstractionRule,
    TraitImplementationRatioRule,
    CompanionObjectCompletenessRule,
    UnusedSealedSubtypesRule,
    SymmetricCodecRule,
    UpperCaseConstantRule,
    IdentifierEntropyRule,
    GitTemporalCoherenceRule,
    FileSizeDispersionRule
  )

  def configured(config: com.blindjudge.infrastructure.config.MetricsConfig): Vector[MarkerRule] =
    all.filter { rule =>
      config.rules.get(rule.definition.id).forall(_.enabled)
    }.map { rule =>
      config.rules.get(rule.definition.id).flatMap(_.weight) match
        case Some(w) => WeightOverrideRule(rule, w)
        case None    => rule
    }

private final class WeightOverrideRule(delegate: MarkerRule, overrideWeight: Double) extends MarkerRule:
  override val definition: MarkerDefinition =
    delegate.definition.copy(weight = overrideWeight)
  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    delegate.evaluate(context).map(_.map(_.copy(definition = definition)))
