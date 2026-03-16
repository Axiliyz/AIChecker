package com.blindjudge.infrastructure.ai_detection.rules

import com.blindjudge.domain.model.AiModel
import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.infrastructure.ai_detection.analysis.AnalysisContext
import zio.UIO

final case class MarkerDefinition(
  id: String,
  name: String,
  level: DetectionLevel,
  weight: Double,
  modelHints: Map[AiModel, Double] = Map.empty
)

final case class RuleEvaluation(
  definition: MarkerDefinition,
  probability: Double,
  evidence: Vector[String],
  modelSignals: Map[AiModel, Double]
)

trait MarkerRule:
  def definition: MarkerDefinition
  def evaluate(context: AnalysisContext): UIO[Option[RuleEvaluation]]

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
        evidence = evidence,
        modelSignals = definition.modelHints.view.mapValues(_ * normalizedProbability).toMap
      )
    }

  def clamp(value: Double): Double =
    math.max(0.0, math.min(1.0, value))
