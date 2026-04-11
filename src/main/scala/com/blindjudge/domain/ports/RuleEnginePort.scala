package com.blindjudge.domain.ports

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.RepositorySnapshot
import com.blindjudge.domain.model.RuleEngineOutput
import zio.IO

trait RuleEnginePort:
  def evaluate(snapshot: RepositorySnapshot): IO[DetectionError, RuleEngineOutput]
