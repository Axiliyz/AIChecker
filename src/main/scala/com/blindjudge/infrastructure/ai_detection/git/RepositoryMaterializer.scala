package com.blindjudge.infrastructure.ai_detection.git

import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.GitHubRepositoryUrl
import com.blindjudge.domain.model.RepositorySource
import com.blindjudge.domain.ports.RepositoryMaterializerPort
import com.blindjudge.infrastructure.config.AppConfig
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import org.eclipse.jgit.api.Git

import com.blindjudge.infrastructure.syntax.zioIsBifunctorMonad
import zio.IO
import zio.ZIO

final class RepositoryMaterializer(config: AppConfig) extends RepositoryMaterializerPort[[E, A] =>> IO[E, A]]:
  def materialize(source: RepositorySource): IO[DetectionError, Path] =
    source match
      case RepositorySource.Local(path) => validateLocalRepository(path)
      case RepositorySource.GitHub(url) => cloneOrRefresh(url)

  private def validateLocalRepository(path: Path): IO[DetectionError, Path] =
    ZIO
      .attempt(path.toAbsolutePath.normalize())
      .mapError(e => DetectionError.InvalidInput(e.getMessage))
      .flatMap { normalized =>
        if Files.isDirectory(normalized) then ZIO.succeed(normalized)
        else ZIO.fail(DetectionError.InvalidInput(s"Local path does not exist or is not a directory: $normalized"))
      }

  private def cloneOrRefresh(url: GitHubRepositoryUrl): IO[DetectionError, Path] =
    val cacheRoot = config.repositoryCacheDir.toAbsolutePath.normalize()
    val targetDir = cacheRoot.resolve(sha256(url.value))
    ZIO.attempt(Files.createDirectories(cacheRoot)).orDie *>
      (if Files.exists(targetDir.resolve(".git")) then refreshRepository(targetDir)
       else cloneRepository(url, targetDir))

  private def cloneRepository(url: GitHubRepositoryUrl, targetDir: Path): IO[DetectionError, Path] =
    ZIO
      .attemptBlocking {
        val git = Git.cloneRepository().setURI(url.value).setDirectory(targetDir.toFile).call()
        try targetDir
        finally git.close()
      }
      .mapError(error =>
        DetectionError.RepositoryClone(s"Unable to clone repository ${url.value}: ${error.getMessage}")
      )

  private def refreshRepository(targetDir: Path): IO[DetectionError, Path] =
    ZIO
      .attemptBlocking {
        val git = Git.open(targetDir.toFile)
        try
          git.pull().call()
          targetDir
        finally git.close()
      }
      .mapError(error => DetectionError.RepositoryAccess(s"Unable to refresh cached repository $targetDir: ${error.getMessage}"))

  private def sha256(value: String): String =
    val digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8))
    digest.map("%02x".format(_)).mkString
