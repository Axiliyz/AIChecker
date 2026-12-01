package com.blindjudge.application.service

import com.blindjudge.domain.config.LevelWeightsConfig
import com.blindjudge.domain.config.ThresholdConfig
import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.DetectedMarker
import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.domain.model.FileAIScore
import com.blindjudge.domain.model.MarkerDefinition
import com.blindjudge.domain.model.MathUtils
import com.blindjudge.domain.model.RuleEvaluation
import zio.ZIO

object ScoreAggregator:
  private val minFiredDenominator = 0.35

  private val baseConfidence = 0.55
  private val scoreDistanceContribution = 0.35
  private val evidenceSaturationCount = 6.0
  private val maxEvidenceContribution = 0.10

  /** ZIO Environment: LevelWeightsConfig is injected via ZLayer. Conceptually isomorphic to Reader[LevelWeightsConfig,
    * A] — the environment channel R in ZIO[R, E, A] serves the same role as Reader's input.
    */
  def aggregate(
      rules: Vector[MarkerDefinition],
      evaluations: Vector[RuleEvaluation],
      thresholds: ThresholdConfig,
      perFileResults: List[FileAIScore] = List.empty
  ): ZIO[LevelWeightsConfig, Nothing, AIDetectionResult] =
    ZIO.serviceWith[LevelWeightsConfig] { levelWeights =>
      aggregatePure(rules, evaluations, thresholds, levelWeights, perFileResults)
    }

  def scoreForFile(
      rules: Vector[MarkerDefinition],
      evaluations: Vector[RuleEvaluation]
  ): ZIO[LevelWeightsConfig, Nothing, Double] =
    ZIO.serviceWith[LevelWeightsConfig] { levelWeights =>
      scoreForFilePure(rules, evaluations, levelWeights)
    }

  private def aggregatePure(
      rules: Vector[MarkerDefinition],
      evaluations: Vector[RuleEvaluation],
      thresholds: ThresholdConfig,
      levelWeights: LevelWeightsConfig,
      perFileResults: List[FileAIScore]
  ): AIDetectionResult =
    val evaluationById = evaluations.map(evaluation => evaluation.definition.id -> evaluation).toMap
    val levelScores =
      DetectionLevel.values.map { level =>
        val levelRules = rules.filter(_.level == level)
        val firedRules = levelRules.filter(r => evaluationById.contains(r.id))
        val weightedScore = firedRules.map { rule =>
          rule.weight * evaluationById(rule.id).probability
        }.sum
        val firedWeight = firedRules.map(_.weight).sum
        level -> clamp(if firedWeight == 0 then 0.0 else weightedScore / firedWeight)
      }.toMap

    val firedLevels = evaluations.map(_.definition.level).toSet
    val (overallNumer, firedDenom) = DetectionLevel.values.foldLeft((0.0, 0.0)) { case ((n, d), level) =>
      val lw = levelWeights.weightFor(level)
      val ls = levelScores(level)
      val newD = if firedLevels.contains(level) then d + lw else d
      (n + ls * lw, newD)
    }
    val overallScore = clamp(overallNumer / math.max(firedDenom, minFiredDenominator))
    val markers = evaluations
      .sortBy(evaluation => -(evaluation.definition.weight * evaluation.probability))
      .map(_.toMarker)
      .toList

    val confidence = clamp(
      baseConfidence +
        math.abs(overallScore - 0.5) * scoreDistanceContribution +
        math.min(1.0, evaluations.size.toDouble / evidenceSaturationCount) * maxEvidenceContribution
    )

    AIDetectionResult(
      overallScore = overallScore,
      levelScores = levelScores,
      markers = markers,
      confidence = confidence,
      explanation = explain(overallScore, thresholds, markers),
      perFileResults = perFileResults
    )

  private def scoreForFilePure(
      rules: Vector[MarkerDefinition],
      evaluations: Vector[RuleEvaluation],
      levelWeights: LevelWeightsConfig
  ): Double =
    val firedById = evaluations.map(e => e.definition.id -> e).toMap
    val levelContributions = DetectionLevel.values.flatMap { level =>
      val firedInLevel = rules.filter(r => r.level == level && firedById.contains(r.id))
      Option.when(firedInLevel.nonEmpty) {
        val wSum = firedInLevel.map(r => r.weight * firedById(r.id).probability).sum
        val wTotal = firedInLevel.map(_.weight).sum
        (levelWeights.weightFor(level), clamp(wSum / wTotal))
      }
    }
    if levelContributions.isEmpty then 0.0
    else
      val (numer, firedDenom) = levelContributions.foldLeft((0.0, 0.0)) { case ((n, d), (lw, ls)) =>
        (n + ls * lw, d + lw)
      }
      clamp(numer / math.max(firedDenom, minFiredDenominator))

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

  private def clamp(value: Double): Double = MathUtils.clamp(value)
