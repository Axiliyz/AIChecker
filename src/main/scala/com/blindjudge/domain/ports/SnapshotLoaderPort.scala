package com.blindjudge.domain.ports

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.RepositorySnapshot
import java.nio.file.Path
import zio.IO

trait SnapshotLoaderPort:
  def load(root: Path): IO[DetectionError, RepositorySnapshot]
