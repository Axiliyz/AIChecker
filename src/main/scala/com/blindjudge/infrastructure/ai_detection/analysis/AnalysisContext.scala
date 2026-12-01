package com.blindjudge.infrastructure.ai_detection.analysis

import com.blindjudge.domain.model.RepositorySnapshot

/** Pre-computed index: trait/parent-type name → number of direct implementors (classes + objects). Built by
  * ScalaMetaAnalyzer in a single AST pass to avoid O(traits × files × nodes) repetition in every cross-file rule that
  * needs impl-count information.
  */
final case class AnalysisContext(
    snapshot: RepositorySnapshot,
    parsedFiles: Vector[ParsedScalaFile],
    traitImplementations: Map[String, Int]
)
