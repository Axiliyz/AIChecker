package com.blindjudge.domain.model

final case class AIDetectionResult(
    overallScore: Double,
    levelScores: Map[DetectionLevel, Double],
    markers: List[DetectedMarker],
    confidence: Double,
    explanation: String,
    perFileResults: List[FileAIScore]
)
