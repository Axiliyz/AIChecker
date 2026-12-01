package com.blindjudge.infrastructure.ai_detection.rules

import cats.syntax.foldable.*
import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.domain.model.MarkerDefinition
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.TreeTraversal
import scala.meta.Defn
import scala.meta.Mod
import scala.meta.Pat
import scala.meta.Term
import scala.meta.prettyprinters.XtensionSyntax

object ExplicitLambdaRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.1", "Explicit lambdas instead of wildcard syntax", DetectionLevel.Syntactic, 0.75)

  // x => x.foo
  private def selectsOnSoleParam(function: Term.Function): Boolean =
    (function.paramClause.values, function.body) match
      case (List(param), body: Term.Select) => body.qual.syntax == param.name.value
      case _                                => false

  // x => f(x)
  private def passesSoleParam(function: Term.Function): Boolean =
    (function.paramClause.values, function.body) match
      case (List(param), body: Term.Apply) =>
        body.argClause.values match
          case List(Term.Name(argument)) => argument == param.name.value
          case _                         => false
      case _ => false

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.parsedFiles
      tree <- file.tree.toVector
      hit <- TreeTraversal.collect(tree) {
        case function: Term.Function if selectsOnSoleParam(function) =>
          s"${file.file.relativePath}:${function.pos.startLine + 1} ${function.syntax.take(120)}"
        case function: Term.Function if passesSoleParam(function) =>
          s"${file.file.relativePath}:${function.pos.startLine + 1} ${function.body.syntax.take(120)}"
      }
    yield hit

    for
      _ <- MarkerRule.guard(matches.nonEmpty)
      _ <- matches.take(5).traverse_(MarkerRule.tell)
    yield MarkerRule.clamp(matches.size.toDouble / 6.0)

object Scala2SyntaxRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition(
      "M-1.4",
      "Scala 2 syntax inside Scala 3 codebase",
      DetectionLevel.Syntactic,
      0.95
    )

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.parsedFiles
      tree <- file.tree.toVector
      hit <- TreeTraversal.collect(tree) {
        case mod: Mod.Implicit =>
          s"${file.file.relativePath}:${mod.pos.startLine + 1} implicit"
        case value @ Defn.Object(_, name, templ) if templ.inits.exists(_.tpe.syntax == "App") =>
          s"${file.file.relativePath}:${value.pos.startLine + 1} object ${name.value} extends App"
        case value: Defn.Class if value.mods.exists {
              case _: Mod.Sealed => true
              case _             => false
            } && value.mods.exists {
              case _: Mod.Abstract => true
              case _               => false
            } =>
          s"${file.file.relativePath}:${value.pos.startLine + 1} sealed abstract class ${value.name.value}"
        case value: Defn.Class if value.templ.inits.map(_.syntax).exists(_.contains("Product with Serializable")) =>
          s"${file.file.relativePath}:${value.pos.startLine + 1} class ${value.name.value} extends Product with Serializable"
      }
    yield hit

    val probability = math.min(1.0, if matches.isEmpty then 0.0 else 0.40 + matches.size.toDouble * 0.35)
    for
      _ <- MarkerRule.guard(probability > 0.0 && matches.nonEmpty)
      _ <- matches.take(6).traverse_(MarkerRule.tell)
    yield probability

object ExcessiveTypeAnnotationsRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.6", "Excessive local type annotations", DetectionLevel.Syntactic, 0.45)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val counts = context.parsedFiles.flatMap(_.tree.toVector).map { tree =>
      val vals = TreeTraversal.collect(tree) {
        case value: Defn.Val => value
        case value: Defn.Var => value
      }
      val annotated = vals.count(_.decltpe.nonEmpty)
      (annotated, vals.size)
    }
    val totalAnnotated = counts.map(_._1).sum
    val totalVals = counts.map(_._2).sum
    val ratio =
      if totalVals == 0 then 0.0
      else totalAnnotated.toDouble / totalVals.toDouble

    val probability = if totalVals >= 6 && ratio > 0.50 then ratio else 0.0
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- MarkerRule.tell(s"annotatedVals=$totalAnnotated totalVals=$totalVals ratio=${"%.2f".format(ratio)}")
    yield probability

object MethodLengthVarianceRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.5", "Low variance in method lengths", DetectionLevel.Syntactic, 0.60)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val lengths = context.parsedFiles.flatMap(_.tree.toVector).flatMap { tree =>
      TreeTraversal.collect(tree) { case definition: Defn.Def =>
        math.max(1, definition.pos.endLine - definition.pos.startLine + 1)
      }
    }
    val probability =
      if lengths.size < 5 then 0.0
      else
        val mean = lengths.sum.toDouble / lengths.size.toDouble
        val variance = lengths.map(length => math.pow(length - mean, 2)).sum / lengths.size.toDouble
        val cv = math.sqrt(variance) / mean
        if cv < 0.60 then MarkerRule.clamp((0.60 - cv) / 0.60 + 0.2) else 0.0

    val evidence =
      Vector(s"methodCount=${lengths.size}", s"lengths=${lengths.sorted.take(10).mkString("[", ", ", "]")}")
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- evidence.traverse_(MarkerRule.tell)
    yield probability

// Scala 3 idiomatic entry-point is `@main def name()`.
// Using `def main(args: Array[String])` inside an object is Scala 2 style —
// a common sign of AI output trained predominantly on Scala 2 corpora.
object Scala2MainMethodRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.7", "Scala 2 def main(args: Array[String]) pattern", DetectionLevel.Syntactic, 0.70)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.parsedFiles
      tree <- file.tree.toVector
      hit <- TreeTraversal.collect(tree) {
        case d: Defn.Def
            if d.name.value == "main" &&
              d.paramClauseGroups
                .flatMap(_.paramClauses)
                .flatMap(_.values)
                .headOption
                .exists(_.decltpe.exists(_.syntax.contains("Array"))) =>
          s"${file.file.relativePath}:${d.pos.startLine + 1} def main(args: Array[String])"
      }
    yield hit

    val probability = if matches.size >= 2 then math.min(1.0, matches.size.toDouble / 2.0) else 0.0
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- matches.take(5).traverse_(MarkerRule.tell)
    yield probability

// Scala 3 uses `if cond then body` without parentheses around the condition.
// Heavy use of `if (...)` parenthesised style indicates Scala 2-trained output.
// Fires when ≥5 `if` branches exist and ≥70% use the parenthesised form.
object IfParenthesisStyleRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.8", "Scala 2 if-parenthesis style", DetectionLevel.Syntactic, 0.60)

  private val IfWithParen = raw".*\bif\s*\(.*".r
  private val IfWithoutParen = raw".*\bif\s+[^(\s].*".r
  // `case ... if guard =>` is a pattern guard, not a standalone if — exclude it
  private val CaseGuard = raw".*\bcase\b.*\bif\b.*".r

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val allLines = context.snapshot.scalaFiles
      .flatMap(_.lines)
      .filterNot(CaseGuard.matches)
    val withParen = allLines.count(IfWithParen.matches)
    val withoutParen = allLines.count(IfWithoutParen.matches)
    val total = withParen + withoutParen
    val ratio = if total == 0 then 0.0 else withParen.toDouble / total.toDouble
    val probability = if total >= 7 && ratio >= 0.70 then MarkerRule.clamp(ratio - 0.20) else 0.0
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- MarkerRule.tell(s"ifWithParen=$withParen ifWithoutParen=$withoutParen ratio=${"%.2f".format(ratio)}")
    yield probability

// Explicit `return` statements are considered an anti-pattern in Scala.
// AI models trained on Java or Scala 2 examples frequently generate `return` where
// idiomatic Scala would use expression-oriented style.
object ReturnStatementRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.9", "Explicit return statements", DetectionLevel.Syntactic, 0.65)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.parsedFiles
      tree <- file.tree.toVector
      hit <- TreeTraversal.collect(tree) { case r: Term.Return =>
        s"${file.file.relativePath}:${r.pos.startLine + 1} return ${r.expr.syntax.take(40)}"
      }
    yield hit

    val probability = if matches.size >= 2 then math.min(1.0, matches.size.toDouble / 2.0) else 0.0
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- matches.take(5).traverse_(MarkerRule.tell)
    yield probability

// AI models routinely validate inputs with `throw new IllegalArgumentException(...)`.
// Idiomatic Scala 3 uses `require()`, ZIO errors, or Option/Either. Seeing ≥2 explicit
// `throw new` constructs signals Java-trained AI output, not functional-style student code.
object ThrowNewExceptionRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.12", "Explicit throw new exception (Java-style validation)", DetectionLevel.Syntactic, 0.65)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.parsedFiles
      tree <- file.tree.toVector
      hit <- TreeTraversal.collect(tree) {
        case t: Term.Throw if t.expr.isInstanceOf[Term.New] =>
          s"${file.file.relativePath}:${t.pos.startLine + 1} throw new ${t.expr.syntax.take(60)}"
      }
    yield hit

    val probability = if matches.size >= 2 then math.min(1.0, matches.size.toDouble / 2.0) else 0.0
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- matches.take(5).traverse_(MarkerRule.tell)
    yield probability

// Anti-idiomatic in Scala: using `var` for mutable accumulators (e.g. `var count = 0`).
// Functional Scala uses fold/reduce instead. Common in AI output trained on Java.
object MutableVarRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.10", "Mutable var accumulator (imperative style)", DetectionLevel.Syntactic, 0.65)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.parsedFiles
      tree <- file.tree.toVector
      hit <- TreeTraversal.collect(tree) { case v: Defn.Var =>
        val name = v.pats.collect { case Pat.Var(n) => n.value }.mkString(", ")
        s"${file.file.relativePath}:${v.pos.startLine + 1} var $name"
      }
    yield hit

    for
      _ <- MarkerRule.guard(matches.nonEmpty)
      _ <- matches.take(5).traverse_(MarkerRule.tell)
    yield math.min(1.0, matches.size.toDouble / 2.0)

// AI systematically marks every override in a sealed hierarchy as `final override`.
// Human students write `override` or forget it entirely; `final override` on every
// method is a telltale pattern of AI-generated ADT implementations.
object FinalOverrideRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.11", "Systematic final override on trait methods", DetectionLevel.Syntactic, 0.65)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val matches = for
      file <- context.parsedFiles
      tree <- file.tree.toVector
      hit <- TreeTraversal.collect(tree) {
        case d: Defn.Def
            if d.mods.exists { case _: Mod.Final => true; case _ => false } &&
              d.mods.exists { case _: Mod.Override => true; case _ => false } =>
          s"${file.file.relativePath}:${d.pos.startLine + 1} final override def ${d.name.value}"
      }
    yield hit

    val probability = if matches.size >= 2 then math.min(1.0, matches.size.toDouble / 3.0) else 0.0
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- matches.take(5).traverse_(MarkerRule.tell)
    yield probability

// AI annotates every step of a for-comprehension with an explanatory comment.
// Idiomatic Scala lets the code speak for itself; commenting each generator
// reflects an AI tendency to over-document mechanical steps.
// Fires when ≥2 for-comprehensions exist and ≥50% of generators have a preceding comment.
object ForComprehensionCommentRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.2", "Comment on every for-comprehension step", DetectionLevel.Syntactic, 0.70)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val data = for
      file <- context.parsedFiles
      tree <- file.tree.toVector
    yield
      val fileCommentLines = file.commentLines.map(_._1).toSet
      val forEnumLists = TreeTraversal.collect(tree) {
        case f: Term.ForYield => f.enums
        case f: Term.For      => f.enums
      }
      val totalGens = forEnumLists.map(_.size).sum
      val commentedGens = forEnumLists.flatten.count(e => fileCommentLines.contains(e.pos.startLine))
      (forEnumLists.size, totalGens, commentedGens)

    val forCount = data.map(_._1).sum
    val totalGens = data.map(_._2).sum
    val totalCommented = data.map(_._3).sum
    val ratio = if totalGens == 0 then 0.0 else totalCommented.toDouble / totalGens.toDouble

    val probability = if forCount >= 2 && ratio >= 0.50 then MarkerRule.clamp(ratio - 0.10) else 0.0
    val evidence = Vector(
      s"forCount=$forCount",
      s"commentedSteps=$totalCommented/$totalGens",
      s"ratio=${"%.2f".format(ratio)}"
    )
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- evidence.traverse_(MarkerRule.tell)
    yield probability

// AI defensively adds a wildcard `case _` to virtually every match expression,
// even when the match is already exhaustive by type or when a partial match is intentional.
// A high ratio of wildcard-bearing matches signals AI output.
// Fires when ≥4 matches exist and ≥70% carry a wildcard arm.
object ExhaustiveMatchEverywhereRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.3", "Wildcard case in every match expression", DetectionLevel.Syntactic, 0.60)

  override def evaluatePure(context: AnalysisContext): EvidenceWriter[Double] =
    val allMatches = for
      file <- context.parsedFiles
      tree <- file.tree.toVector
      m <- TreeTraversal.collect(tree) { case m: Term.Match => m }
    yield m

    val withWildcard = allMatches.count { m =>
      m.cases.exists(c =>
        c.pat match
          case _: Pat.Wildcard               => true
          case Pat.Typed(_: Pat.Wildcard, _) => true
          case _                             => false
      )
    }

    val total = allMatches.size
    val ratio = if total == 0 then 0.0 else withWildcard.toDouble / total.toDouble

    val probability = if total >= 4 && ratio >= 0.70 then MarkerRule.clamp(ratio - 0.30) else 0.0
    val evidence = Vector(
      s"totalMatches=$total",
      s"withWildcard=$withWildcard",
      s"ratio=${"%.2f".format(ratio)}"
    )
    for
      _ <- MarkerRule.guard(probability > 0.0)
      _ <- evidence.traverse_(MarkerRule.tell)
    yield probability
