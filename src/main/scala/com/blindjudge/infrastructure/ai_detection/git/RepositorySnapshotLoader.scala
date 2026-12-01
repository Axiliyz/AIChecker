package com.blindjudge.infrastructure.ai_detection.git

import com.blindjudge.domain.config.AnalysisConfig
import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.RepositorySnapshot
import com.blindjudge.domain.model.SourceFile
import com.blindjudge.domain.ports.SnapshotLoaderPort
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import scala.jdk.CollectionConverters.*
import zio.IO
import zio.ZIO

final class RepositorySnapshotLoader(
    config: AnalysisConfig,
    gitMetadataReader: GitMetadataReader
) extends SnapshotLoaderPort:
  def load(root: Path): IO[DetectionError, RepositorySnapshot] =
    for
      scalaFiles <- ZIO
        .attemptBlocking(collectScalaFiles(root))
        .mapError(error => DetectionError.RepositoryInspection(s"Unable to read repository files: ${error.getMessage}"))
      gitMetadata <- gitMetadataReader.read(root)
      hasApplicationConf <- ZIO
        .attemptBlocking(detectApplicationConf(root))
        .mapError(error => DetectionError.RepositoryInspection(s"Unable to inspect config files: ${error.getMessage}"))
    yield RepositorySnapshot(
      root = root,
      scalaFiles = scalaFiles,
      hasApplicationConf = hasApplicationConf,
      gitMetadata = gitMetadata
    )

  private val MaxWalkDepth = 20

  private def collectScalaFiles(root: Path): Vector[SourceFile] =
    val stream = Files.walk(root, MaxWalkDepth)
    try
      stream
        .iterator()
        .asScala
        .filter(path =>
          Files.isRegularFile(path) && (path.getFileName.toString.endsWith(".scala") || path.getFileName.toString
            .endsWith(".sc"))
        )
        .filterNot(RepositorySnapshotLoader.isExcluded(root, _))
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
        !RepositorySnapshotLoader.isExcluded(root, path) && Files
          .isRegularFile(path) && path.getFileName.toString == "application.conf"
      }
    finally stream.close()

object RepositorySnapshotLoader:
  private val ExcludedDirs = Set("target", "node_modules")

  // Скрытые папки (.git, .cache с клонами чужих репозиториев, .bsp, .metals) — не код проекта
  private[git] def isExcluded(root: Path, path: Path): Boolean =
    val relative = root.relativize(path)
    (0 until relative.getNameCount - 1).exists { i =>
      val name = relative.getName(i).toString
      name.startsWith(".") || ExcludedDirs.contains(name)
    }
