package com.blindjudge.infrastructure.ai_detection.git

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.RepositorySnapshot
import com.blindjudge.domain.model.SourceFile
import com.blindjudge.domain.ports.SnapshotLoaderPort
import com.blindjudge.infrastructure.config.AnalysisConfig
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import com.blindjudge.infrastructure.syntax.zioIsBifunctorMonad
import scala.jdk.CollectionConverters.*
import zio.IO
import zio.ZIO

final class RepositorySnapshotLoader(
  config: AnalysisConfig,
  gitMetadataReader: GitMetadataReader
) extends SnapshotLoaderPort[[E, A] =>> IO[E, A]]:
  private val ExcludedDirs = Set(".git", "target", ".bloop", ".metals", ".idea", "node_modules")

  def load(root: Path): IO[DetectionError, RepositorySnapshot] =
    for
      scalaFiles <- ZIO.attemptBlocking(collectScalaFiles(root))
        .mapError(error => DetectionError.RepositoryInspection(s"Unable to read repository files: ${error.getMessage}"))
      gitMetadata <- gitMetadataReader.read(root)
      hasApplicationConf <- ZIO.attemptBlocking(detectApplicationConf(root))
        .mapError(error => DetectionError.RepositoryInspection(s"Unable to inspect config files: ${error.getMessage}"))
    yield RepositorySnapshot(
      root = root,
      scalaFiles = scalaFiles,
      hasApplicationConf = hasApplicationConf,
      gitMetadata = gitMetadata
    )

  private def isExcluded(root: Path, path: Path): Boolean =
    val relative = root.relativize(path)
    (0 until relative.getNameCount).exists(i => ExcludedDirs.contains(relative.getName(i).toString))

  private val MaxWalkDepth = 20

  private def collectScalaFiles(root: Path): Vector[SourceFile] =
    val stream = Files.walk(root, MaxWalkDepth)
    try
      stream.iterator().asScala
        .filter(path => Files.isRegularFile(path) && (path.getFileName.toString.endsWith(".scala") || path.getFileName.toString.endsWith(".sc")))
        .filterNot(isExcluded(root, _))
        .filter(path => Files.size(path) <= config.maxFileSizeBytes)
        .take(config.maxFiles)
        .map { path =>
          val content = Files.readString(path, StandardCharsets.UTF_8)
          SourceFile(
            relativePath = root.relativize(path).toString.replace('\\', '/'),
            lines = content.linesIterator.toVector
          )
        }
        .toVector
    finally stream.close()

  private def detectApplicationConf(root: Path): Boolean =
    val stream = Files.walk(root)
    try
      stream.iterator().asScala.exists { path =>
        !isExcluded(root, path) && Files.isRegularFile(path) && path.getFileName.toString == "application.conf"
      }
    finally stream.close()
