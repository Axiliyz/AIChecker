package com.blindjudge.domain.model

/** Aggregate output of the rule engine over a RepositorySnapshot.
 *
 *  @param ruleDefinitions    Definitions of all rules that were evaluated (used by ScoreAggregator
 *                            as the universe of known rules when computing level denominators).
 *  @param globalEvaluations  Evaluations produced by running every rule over the entire snapshot.
 *  @param perFileEvaluations Per-file evaluations produced by running per-file-applicable rules
 *                            against each individual source file.
 */
final case class RuleEngineOutput(
  ruleDefinitions: Vector[MarkerDefinition],
  globalEvaluations: Vector[RuleEvaluation],
  perFileEvaluations: Vector[PerFileEvaluations]
)
