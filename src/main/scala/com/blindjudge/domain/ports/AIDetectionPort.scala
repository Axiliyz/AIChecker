package com.blindjudge.domain.ports

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.RepositorySource
import zio.IO

trait AIDetectionPort:
  def analyze(source: RepositorySource): IO[DetectionError, AIDetectionResult]
