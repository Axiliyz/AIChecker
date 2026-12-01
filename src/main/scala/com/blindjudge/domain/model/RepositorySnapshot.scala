package com.blindjudge.domain.model

import java.nio.file.Path

final case class RepositorySnapshot(
    root: Path,
    scalaFiles: Vector[SourceFile],
    hasApplicationConf: Boolean,
    gitMetadata: Option[GitMetadata]
)
