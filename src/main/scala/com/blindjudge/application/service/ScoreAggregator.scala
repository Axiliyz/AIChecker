package com.blindjudge.application.service

import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.AiModel
import com.blindjudge.domain.model.DetectedMarker
import com.blindjudge.domain.model.DetectionLevel
import com.blindjudge.domain.model.FileAIScore
import com.blindjudge.infrastructure.ai_detection.rules.MarkerRule
import com.blindjudge.infrastructure.ai_detection.rules.RuleEvaluation
import com.blindjudge.infrastructure.config.ThresholdConfig

object ScoreAggregator:
  def aggregate(
    rules: Vector[MarkerRule],
    evaluations: Vector[RuleEvaluation],
    thresholds: ThresholdConfig,
    perFileResults: List[FileAIScore] = List.empty
  ): AIDetectionResult =
    val evaluationById = evaluations.map(evaluation => evaluation.definition.id -> evaluation).toMap
    val levelScores =
      DetectionLevel.values.map { level =>
        val levelRules = rules.filter(_.definition.level == level)
        val firedRules = levelRules.filter(r => evaluationById.contains(r.definition.id))
        val weightedScore = firedRules.map { rule =>
          rule.definition.weight * evaluationById(rule.definition.id).probability
        }.sum
        val firedWeight = firedRules.map(_.definition.weight).sum
        level.index -> clamp(if firedWeight == 0 then 0.0 else weightedScore / firedWeight)
      }.toMap

    // Use fired-levels-only denominator (same logic as scoreForFile) so that
    // Structural/Semantic levels that never fire for non-ZIO student code don't
    // suppress the score of projects where only Lexical/Syntactic rules triggered.
    val firedLevels = evaluations.map(_.definition.level).toSet
    val (overallNumer, firedDenom) = DetectionLevel.values.foldLeft((0.0, 0.0)) {
      case ((n, d), level) =>
        val ls = levelScores(level.index)
        val newD = if firedLevels.contains(level) then d + level.weight else d
        (n + ls * level.weight, newD)
    }
    val overallScore = clamp(overallNumer / math.max(firedDenom, 0.35))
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
      explanation = explain(overallScore, thresholds, markers),
      perFileResults = perFileResults
    )

  // Per-file scoring: denominator includes only levels where at least one rule fired.
  // This avoids Structural/Semantic levels (which need ZIO fibers or 4+ files) always
  // zeroing out 55% of the weight for typical student submissions.
  def scoreForFile(rules: Vector[MarkerRule], evaluations: Vector[RuleEvaluation]): Double =
    val firedById = evaluations.map(e => e.definition.id -> e).toMap
    val levelContributions = DetectionLevel.values.flatMap { level =>
      val firedInLevel = rules.filter(r => r.definition.level == level && firedById.contains(r.definition.id))
      Option.when(firedInLevel.nonEmpty) {
        val wSum   = firedInLevel.map(r => r.definition.weight * firedById(r.definition.id).probability).sum
        val wTotal = firedInLevel.map(_.definition.weight).sum
        (level.weight, clamp(wSum / wTotal))
      }
    }
    if levelContributions.isEmpty then 0.0
    else
      val (numer, firedDenom) = levelContributions.foldLeft((0.0, 0.0)) {
        case ((n, d), (lw, ls)) => (n + ls * lw, d + lw)
      }
      // A single weak signal in one level shouldn't score the same as that signal
      // firing across the full evidence space. Floor at Lexical+Syntactic weight (0.35)
      // so narrow evidence is penalised proportionally.
      val denom = math.max(firedDenom, 0.35)
      clamp(numer / denom)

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
