package com.blindjudge.infrastructure.ai_detection.git

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.GitMetadata
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import org.eclipse.jgit.api.Git
import scala.jdk.CollectionConverters.*
import zio.IO
import zio.ZIO

final class GitMetadataReader:
  def read(repositoryRoot: Path): IO[DetectionError, Option[GitMetadata]] =
    if !Files.exists(repositoryRoot.resolve(".git")) then ZIO.succeed(None)
    else
      ZIO
        .attemptBlocking {
          val git = Git.open(repositoryRoot.toFile)
          try
            val commits = git.log().setMaxCount(256).call().asScala.toVector
            val instants = commits.map(commit => Instant.ofEpochSecond(commit.getCommitTime.toLong)).sorted
            val authors = commits.map(_.getAuthorIdent.getEmailAddress).filter(_.nonEmpty).distinct
            Some(
              GitMetadata(
                commitCount = commits.size,
                firstCommitAt = instants.headOption,
                lastCommitAt = instants.lastOption,
                distinctAuthors = authors.size
              )
            )
          finally git.close()
        }
        .mapError(error => DetectionError.RepositoryInspection(s"Unable to inspect git metadata: ${error.getMessage}"))
