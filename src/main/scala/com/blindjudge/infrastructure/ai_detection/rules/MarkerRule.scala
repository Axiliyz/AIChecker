package com.blindjudge.infrastructure.ai_detection.rules

import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.domain.model.MathUtils
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import zio.UIO

final case class MarkerDefinition(
  id: String,
  name: String,
  level: DetectionLevel,
  weight: Double
)

final case class RuleEvaluation(
  definition: MarkerDefinition,
  probability: Double,
  evidence: Vector[String]
)

trait MarkerRule:
  def definition: MarkerDefinition
  def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]]
  def perFileApplicable: Boolean = false

object MarkerRule:
  def triggered(
    definition: MarkerDefinition,
    probability: Double,
    evidence: Vector[String]
  ): Option[RuleEvaluation] =
    val normalizedProbability = clamp(probability)
    Option.when(evidence.nonEmpty && normalizedProbability > 0.0) {
      RuleEvaluation(
        definition = definition,
        probability = normalizedProbability,
        evidence = evidence
      )
    }

  def clamp(value: Double): Double = MathUtils.clamp(value)
