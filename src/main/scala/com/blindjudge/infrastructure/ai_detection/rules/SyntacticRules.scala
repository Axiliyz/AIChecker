package com.blindjudge.infrastructure.ai_detection.rules

import com.blindjudge.domain.model.AiModel
import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import com.blindjudge.infrastructure.ai_detection.analysis.TreeTraversal
import scala.meta.Defn
import scala.meta.Init
import scala.meta.Mod
import scala.meta.Term
import scala.meta.Type
import scala.meta.prettyprinters.XtensionSyntax
import zio.UIO
import zio.ZIO

object ExplicitLambdaRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.1", "Explicit lambdas instead of wildcard syntax", DetectionLevel.Syntactic, 0.75)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val matches = for
        file <- context.parsedFiles
        tree <- file.tree.toVector
        hit <- TreeTraversal.collect(tree) {
          case function @ Term.Function(List(param), body: Term.Select)
              if body.qual.syntax == param.name.value =>
            s"${file.file.relativePath}:${function.pos.startLine + 1} ${function.syntax.take(120)}"
          case function @ Term.Function(List(param), body @ Term.Apply(_, List(Term.Name(argument))))
              if argument == param.name.value =>
            s"${file.file.relativePath}:${function.pos.startLine + 1} ${body.syntax.take(120)}"
        }
      yield hit

      MarkerRule.triggered(definition, matches.size.toDouble / 6.0, matches.take(5))
    }

object Scala2SyntaxRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition(
      "M-1.4",
      "Scala 2 syntax inside Scala 3 codebase",
      DetectionLevel.Syntactic,
      0.95,
      modelHints = Map(AiModel.GPT4 -> 1.0, AiModel.Gemini -> 0.75)
    )

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val matches = for
        file <- context.parsedFiles
        tree <- file.tree.toVector
        hit <- TreeTraversal.collect(tree) {
          case mod: Mod.Implicit =>
            s"${file.file.relativePath}:${mod.pos.startLine + 1} implicit"
          case value @ Defn.Object(_, name, templ)
              if templ.inits.exists {
                case Init(Type.Name("App"), _, _) => true
                case _                            => false
              } =>
            s"${file.file.relativePath}:${value.pos.startLine + 1} object ${name.value} extends App"
          case value @ Defn.Class(mods, name, _, _, _)
              if mods.exists {
                case _: Mod.Sealed => true
                case _             => false
              } && mods.exists {
                case _: Mod.Abstract => true
                case _               => false
              } =>
            s"${file.file.relativePath}:${value.pos.startLine + 1} sealed abstract class ${name.value}"
          case value @ Defn.Class(_, name, _, _, templ)
              if templ.inits.map(_.syntax).exists(_.contains("Product with Serializable")) =>
            s"${file.file.relativePath}:${value.pos.startLine + 1} class ${name.value} extends Product with Serializable"
        }
      yield hit

      MarkerRule.triggered(definition, matches.size.toDouble / 2.0, matches.take(6))
    }

object ExcessiveTypeAnnotationsRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.6", "Excessive local type annotations", DetectionLevel.Syntactic, 0.45)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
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

      MarkerRule.triggered(
        definition,
        if totalVals >= 6 && ratio > 0.50 then ratio else 0.0,
        Vector(s"annotatedVals=$totalAnnotated totalVals=$totalVals ratio=${"%.2f".format(ratio)}")
      )
    }

object MethodLengthVarianceRule extends MarkerRule:
  override val definition: MarkerDefinition =
    MarkerDefinition("M-1.5", "Low variance in method lengths", DetectionLevel.Syntactic, 0.60)

  override def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      val lengths = context.parsedFiles.flatMap(_.tree.toVector).flatMap { tree =>
        TreeTraversal.collect(tree) {
          case definition: Defn.Def => math.max(1, definition.pos.endLine - definition.pos.startLine + 1)
        }
      }
      val probability =
        if lengths.size < 4 then 0.0
        else
          val mean = lengths.sum.toDouble / lengths.size.toDouble
          val variance = lengths.map(length => math.pow(length - mean, 2)).sum / lengths.size.toDouble
          val cv = math.sqrt(variance) / mean
          if cv < 0.60 then MarkerRule.clamp((0.60 - cv) / 0.60 + 0.2) else 0.0

      MarkerRule.triggered(
        definition,
        probability,
        Vector(s"methodCount=${lengths.size}", s"lengths=${lengths.sorted.take(10).mkString("[", ", ", "]")}")
      )
    }
