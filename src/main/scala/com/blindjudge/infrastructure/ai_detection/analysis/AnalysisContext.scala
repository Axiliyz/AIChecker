package com.blindjudge.infrastructure.ai_detection.analysis

import com.blindjudge.domain.model.RepositorySnapshot

final case class AnalysisContext(
  snapshot: RepositorySnapshot,
  parsedFiles: Vector[ParsedScalaFile]
)
