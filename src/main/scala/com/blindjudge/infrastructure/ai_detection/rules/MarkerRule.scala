package com.blindjudge.infrastructure.ai_detection.rules

import cats.data.WriterT
import cats.syntax.foldable.*
import com.blindjudge.domain.model.MarkerDefinition
import com.blindjudge.domain.model.MathUtils
import com.blindjudge.domain.model.RuleEvaluation
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import zio.UIO
import zio.ZIO

// Writer Monad for rule evaluation: accumulates evidence (Vector[String]) alongside a probability.
// WriterT[Option, W, A].run : Option[(W, A)]
//   None  -> rule did not fire (silent)
//   Some  -> (accumulated evidence, probability)
// Option as the base monad gives short-circuit semantics: guard(false) silences the whole chain.
type EvidenceWriter[A] = WriterT[Option, Vector[String], A]

trait MarkerRule:
  def definition: MarkerDefinition
  def perFileApplicable: Boolean = true

  /** Pure evaluation using Writer Monad.
   *  Rules use for-comprehensions with `guard` (short-circuit on false)
   *  and `tell` (accumulate evidence) to compose the result monadically.
   */
  def evaluatePure(context: AnalysisContext): EvidenceWriter[Double]

  /** Lifts pure evaluation into ZIO. */
  final def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]] =
    ZIO.succeed {
      evaluatePure(context).run.map { case (evidence, probability) =>
        RuleEvaluation(definition, probability, evidence)
      }
    }

object MarkerRule:
  /** Silent — rule did not fire */
  val silent: EvidenceWriter[Double] = WriterT(None)

  /** Writer Monad `tell`: appends a single evidence entry to the accumulated log. */
  def tell(msg: String): EvidenceWriter[Unit] =
    WriterT(Some((Vector(msg), ())))

  /** Guard: continues the monadic chain if true, short-circuits to silent if false.
   *  Uses Option's Monad — None propagates through flatMap, silencing subsequent tells.
   */
  def guard(condition: Boolean): EvidenceWriter[Unit] =
    WriterT(Option.when(condition)((Vector.empty[String], ())))

  /** Convenience for tests: builds RuleEvaluation directly from (definition, probability, evidence). */
  def triggered(defn: MarkerDefinition, probability: Double, evidence: Vector[String]): Option[RuleEvaluation] =
    val p = clamp(probability)
    if evidence.nonEmpty && p > 0.0 then Some(RuleEvaluation(defn, p, evidence))
    else None

  def clamp(value: Double): Double = MathUtils.clamp(value)
