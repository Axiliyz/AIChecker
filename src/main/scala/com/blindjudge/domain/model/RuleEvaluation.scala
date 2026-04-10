package com.blindjudge.domain.model

/** Result of evaluating a single MarkerRule against a RepositorySnapshot.
 *  Lives in domain so that the application layer (ScoreAggregator, AIDetectionService)
 *  can work with evaluation results without depending on infrastructure rule implementations.
 */
final case class RuleEvaluation(
  definition: MarkerDefinition,
  probability: Double,
  evidence: Vector[String]
):
  def toMarker: DetectedMarker =
    DetectedMarker(
      id           = definition.id,
      name         = definition.name,
      level        = definition.level,
      evidence     = evidence.mkString("; "),
      weight       = definition.weight,
      aiProbability = probability
    )
