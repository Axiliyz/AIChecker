package com.blindjudge.domain.model

/** Pure descriptor of a detection rule: id, human-readable name, detection level, and weight used by ScoreAggregator to
  * compute the overall AI-probability score. Lives in domain so that the application layer (ScoreAggregator) can
  * reference it without depending on infrastructure rule implementations.
  */
final case class MarkerDefinition(
    id: String,
    name: String,
    level: DetectionLevel,
    weight: Double
)
