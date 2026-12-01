package com.blindjudge.domain.model

/** Rule evaluation results scoped to a single source file. Produced by RuleEnginePort and consumed by
  * AIDetectionService to compute per-file scores.
  */
final case class PerFileEvaluations(
    relativePath: String,
    evaluations: Vector[RuleEvaluation]
)
