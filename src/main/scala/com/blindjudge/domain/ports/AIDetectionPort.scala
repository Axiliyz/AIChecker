package com.blindjudge.domain.ports

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.RepositorySource
import zio.IO
import zio.ZIO

trait AIDetectionPort:
  def analyze(source: RepositorySource): IO[DetectionError, AIDetectionResult]

object AIDetectionPort:
  def analyze(source: RepositorySource): ZIO[AIDetectionPort, DetectionError, AIDetectionResult] =
    ZIO.serviceWithZIO[AIDetectionPort](_.analyze(source))
