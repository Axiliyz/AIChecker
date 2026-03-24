package com.blindjudge.domain.model

final case class AIDetectionResult(
  overallScore: Double,
  levelScores: Map[Int, Double],
  mostLikelyModel: Option[String],
  markers: List[DetectedMarker],
  confidence: Double,
  explanation: String,
  perFileResults: List[FileAIScore]
)
