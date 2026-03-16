package com.blindjudge.domain.model

import java.nio.file.Path

sealed trait RepositorySource derives CanEqual

object RepositorySource:
  final case class GitHub(url: GitHubRepositoryUrl) extends RepositorySource
  final case class Local(path: Path) extends RepositorySource
