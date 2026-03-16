package com.blindjudge.domain.model

import java.net.URI
import scala.util.Try

opaque type GitHubRepositoryUrl = String

object GitHubRepositoryUrl:
  private val GithubHost = "github.com"
  private val RepoPathPattern = "^/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+(?:\\.git)?/?$".r

  def fromString(value: String): Either[String, GitHubRepositoryUrl] =
    Try(URI.create(value.trim))
      .toEither
      .left
      .map(_.getMessage)
      .flatMap { uri =>
        val normalizedPath = Option(uri.getPath).getOrElse("")
        val valid =
          uri.getScheme == "https" &&
            Option(uri.getHost).contains(GithubHost) &&
            RepoPathPattern.matches(normalizedPath)
        Either.cond(valid, normalize(uri), s"Unsupported GitHub repository URL: $value")
      }

  extension (url: GitHubRepositoryUrl)
    def value: String = url

  private def normalize(uri: URI): GitHubRepositoryUrl =
    val withoutSlash = Option(uri.getPath).getOrElse("").stripSuffix("/").stripSuffix(".git")
    s"https://$GithubHost$withoutSlash"
