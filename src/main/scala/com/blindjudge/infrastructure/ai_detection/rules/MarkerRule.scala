package com.blindjudge.infrastructure.ai_detection.rules

import cats.Id
import cats.arrow.FunctionK
import cats.data.WriterT
import com.blindjudge.domain.model.MarkerDefinition
import com.blindjudge.domain.model.MathUtils
import com.blindjudge.domain.model.RuleEvaluation
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import zio.UIO
import zio.ZIO

// Package-level type alias: Writer monad — EvidenceWriter[Double] ≅ Writer[Vector[String], Double]
// WriterT[Option, Vector[String], A].run: Option[(Vector[String], A)]
//   None  → rule did not fire (silent)
//   Some  → (evidence, probability)
type EvidenceWriter[A] = WriterT[Option, Vector[String], A]

trait MarkerRule:
  def definition: MarkerDefinition
  // Default true: the majority of rules operate on individual files.
  // Rules that require cross-file aggregation (git history, file-size dispersion, etc.)
  // override this to false.
  def perFileApplicable: Boolean = true

  /** Pure evaluation: returns an EvidenceWriter that either fires (Some) or is silent (None). */
  def evaluatePure(context: AnalysisContext): EvidenceWriter[Double]

  /** Natural Transformation Id ~> UIO, applied via the companion FunctionK.
   *  evaluatePure(context).run : Id[Option[(Vector[String], Double)]]
   *  liftToUIO lifts it into    : UIO[Option[(Vector[String], Double)]]
   */
  final def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    MarkerRule.liftToUIO(evaluatePure(context).run).map {
      _.map { case (evidence, probability) =>
        RuleEvaluation(definition, probability, evidence)
      }
    }

object MarkerRule:
  /** Proper Natural Transformation: Id ~> UIO as FunctionK */
  val liftToUIO: FunctionK[Id, UIO] = new FunctionK[Id, UIO]:
    override def apply[A](fa: Id[A]): UIO[A] = ZIO.succeed(fa)

  /** Silent — rule did not fire */
  val silent: EvidenceWriter[Double] = WriterT(None)

  /** Fired — WriterT carrying (evidence, probability) */
  def triggered(probability: Double, evidence: Vector[String]): EvidenceWriter[Double] =
    val normalizedProbability = clamp(probability)
    if evidence.nonEmpty && normalizedProbability > 0.0 then
      WriterT(Some((evidence, normalizedProbability)))
    else
      silent

  def clamp(value: Double): Double = MathUtils.clamp(value)
