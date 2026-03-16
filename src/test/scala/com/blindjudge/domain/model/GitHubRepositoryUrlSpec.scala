package com.blindjudge.domain.model

import zio.test.Assertion.*
import zio.test.ZIOSpecDefault
import zio.test.assert
import zio.test.assertTrue
import zio.test.test
import zio.test.suite

object GitHubRepositoryUrlSpec extends ZIOSpecDefault:
  override def spec =
    suite("GitHubRepositoryUrl")(
      test("accepts canonical GitHub https URL") {
        val result = GitHubRepositoryUrl.fromString("https://github.com/owner/repo/")
        assert(result.map(_.value))(isRight(equalTo("https://github.com/owner/repo")))
      },
      test("normalizes trailing slash") {
        val result = GitHubRepositoryUrl.fromString("https://github.com/owner/repo/")
        assert(result.map(_.value))(isRight(equalTo("https://github.com/owner/repo")))
      },
      test("strips .git suffix during normalization") {
        val result = GitHubRepositoryUrl.fromString("https://github.com/owner/repo.git")
        assert(result.map(_.value))(isRight(equalTo("https://github.com/owner/repo")))
      },
      test("strips .git/ suffix during normalization") {
        val result = GitHubRepositoryUrl.fromString("https://github.com/owner/repo.git/")
        assert(result.map(_.value))(isRight(equalTo("https://github.com/owner/repo")))
      },
      test("produces same value for URL with and without .git") {
        val withGit = GitHubRepositoryUrl.fromString("https://github.com/owner/repo.git")
        val without = GitHubRepositoryUrl.fromString("https://github.com/owner/repo")
        assertTrue(
          withGit.isRight,
          without.isRight,
          withGit.map(_.value) == without.map(_.value)
        )
      },
      test("rejects non-GitHub host") {
        val result = GitHubRepositoryUrl.fromString("https://gitlab.com/owner/repo")
        assert(result)(isLeft(containsString("Unsupported GitHub repository URL")))
      },
      test("rejects HTTP scheme") {
        val result = GitHubRepositoryUrl.fromString("http://github.com/owner/repo")
        assert(result)(isLeft)
      },
      test("rejects SSH URL") {
        val result = GitHubRepositoryUrl.fromString("git@github.com:owner/repo.git")
        assert(result)(isLeft)
      },
      test("rejects URL with extra path segments") {
        val result = GitHubRepositoryUrl.fromString("https://github.com/owner/repo/tree/main")
        assert(result)(isLeft)
      },
      test("rejects empty string") {
        val result = GitHubRepositoryUrl.fromString("")
        assert(result)(isLeft)
      },
      test("rejects GitHub URL without repo name") {
        val result = GitHubRepositoryUrl.fromString("https://github.com/owner")
        assert(result)(isLeft)
      },
      test("accepts owner and repo with dots and hyphens") {
        val result = GitHubRepositoryUrl.fromString("https://github.com/my-org/my-project.scala")
        assertTrue(result.isRight)
      },
      test("trims whitespace from input") {
        val result = GitHubRepositoryUrl.fromString("  https://github.com/owner/repo  ")
        assertTrue(result.isRight)
      }
    )
