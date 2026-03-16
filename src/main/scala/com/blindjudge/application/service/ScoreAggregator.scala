package com.blindjudge.application.service

import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.AiModel
import com.blindjudge.domain.model.DetectedMarker
import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.infrastructure.ai_detection.rules.MarkerRule
import com.blindjudge.infrastructure.ai_detection.rules.RuleEvaluation
import com.blindjudge.infrastructure.config.ThresholdConfig

object ScoreAggregator:
  def aggregate(
    rules: Vector[MarkerRule],
    evaluations: Vector[RuleEvaluation],
    thresholds: ThresholdConfig
  ): AIDetectionResult =
    val evaluationById = evaluations.map(evaluation => evaluation.definition.id -> evaluation).toMap
    val levelScores =
      DetectionLevel.values.map { level =>
        val levelRules = rules.filter(_.definition.level == level)
        val weightedScore = levelRules.map { rule =>
          val probability = evaluationById.get(rule.definition.id).map(_.probability).getOrElse(0.0)
          rule.definition.weight * probability
        }.sum
        val totalWeight = levelRules.map(_.definition.weight).sum
        level.index -> clamp(if totalWeight == 0 then 0.0 else weightedScore / totalWeight)
      }.toMap

    val overallScore = clamp(
      DetectionLevel.values.map(level => levelScores(level.index) * level.weight).sum
    )
    val markers = evaluations
      .sortBy(evaluation => -(evaluation.definition.weight * evaluation.probability))
      .map { evaluation =>
        DetectedMarker(
          id = evaluation.definition.id,
          name = evaluation.definition.name,
          level = evaluation.definition.level.index,
          evidence = evaluation.evidence.mkString("; "),
          weight = evaluation.definition.weight,
          aiProbability = evaluation.probability
        )
      }
      .toList

    val confidence = clamp(
      0.55 +
        math.abs(overallScore - 0.5) * 0.35 +
        math.min(1.0, evaluations.size.toDouble / 6.0) * 0.10
    )

    AIDetectionResult(
      overallScore = overallScore,
      levelScores = levelScores,
      mostLikelyModel = inferModel(evaluations),
      markers = markers,
      confidence = confidence,
      explanation = explain(overallScore, thresholds, markers)
    )

  private def inferModel(evaluations: Vector[RuleEvaluation]): Option[String] =
    val scored = evaluations
      .flatMap(_.modelSignals)
      .groupMapReduce(_._1)(_._2)(_ + _)
      .toVector
      .sortBy { case (_, score) => -score }

    scored match
      case (model, score) +: (_, runnerUp) +: _ if score >= 0.45 && (score - runnerUp) >= 0.10 => Some(renderModel(model))
      case (model, score) +: _ if score >= 0.45                                                 => Some(renderModel(model))
      case _                                                                                    => None

  private def renderModel(model: AiModel): String =
    model match
      case AiModel.Claude  => "Claude"
      case AiModel.GPT4    => "GPT-4"
      case AiModel.Gemini  => "Gemini"
      case AiModel.Copilot => "Copilot"

  private def explain(
    score: Double,
    thresholds: ThresholdConfig,
    markers: List[DetectedMarker]
  ): String =
    val verdict =
      if score >= thresholds.likelyAi then "Высокая вероятность AI-генерации."
      else if score >= thresholds.ambiguous then "Сигнал смешанный: требуется ручная проверка преподавателем."
      else "Сильных признаков AI-генерации не обнаружено."
    val topMarkers =
      markers.take(3).map(marker => s"${marker.id} (${(marker.aiProbability * 100).round}%)").mkString(", ")
    if topMarkers.nonEmpty then s"$verdict Ключевые маркеры: $topMarkers."
    else verdict

  private def clamp(value: Double): Double =
    math.max(0.0, math.min(1.0, value))
