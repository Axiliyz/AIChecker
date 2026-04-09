package com.blindjudge.domain.ports

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.RepositorySource
import java.nio.file.Path
import zio.IO

trait RepositoryMaterializerPort:
  def materialize(source: RepositorySource): IO[DetectionError, Path]
