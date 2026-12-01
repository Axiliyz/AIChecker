package com.blindjudge.domain.model

final case class DetectedMarker(
    id: String,
    name: String,
    level: DetectionLevel,
    evidence: String,
    weight: Double,
    aiProbability: Double
)
