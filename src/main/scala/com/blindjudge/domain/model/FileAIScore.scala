package com.blindjudge.domain.model

final case class FileAIScore(
    fileName: String,
    score: Double,
    markers: List[DetectedMarker]
)
