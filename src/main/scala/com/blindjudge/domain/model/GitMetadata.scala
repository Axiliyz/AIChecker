package com.blindjudge.domain.model

import java.time.Instant

final case class GitMetadata(
    commitCount: Int,
    firstCommitAt: Option[Instant],
    lastCommitAt: Option[Instant],
    distinctAuthors: Int
)
