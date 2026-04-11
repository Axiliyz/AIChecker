package com.blindjudge

import com.blindjudge.domain.model.RepositorySource
import java.nio.file.Path
import zio.test.Assertion.*
import zio.test.ZIOSpecDefault
import zio.test.assert
import zio.test.assertTrue
import zio.test.suite
import zio.test.test

object CliArgsSpec extends ZIOSpecDefault:
  override def spec =
    suite("CliArgs.parse")(
      suite("--local-path and --repo-url")(
        test("parses --repo-url with GitHub URL") {
          val result = CliArgs.parse(List("--repo-url", "https://github.com/owner/repo"))
          assertTrue(
            result.isRight,
            result.toOption.get.json == false,
            result.toOption.get.source.isInstanceOf[RepositorySource.GitHub]
          )
        },
        test("parses bare GitHub URL without flag") {
          val result = CliArgs.parse(List("https://github.com/owner/repo"))
          assertTrue(
            result.isRight,
            result.toOption.get.source.isInstanceOf[RepositorySource.GitHub]
          )
        },
        test("parses --local-path") {
          val result = CliArgs.parse(List("--local-path", "C:/some/path"))
          assertTrue(
            result.isRight,
            result.toOption.get.source == RepositorySource.Local(Path.of("C:/some/path")),
            result.toOption.get.json == false
          )
        },
        test("parses --json flag with --repo-url") {
          val result = CliArgs.parse(List("--repo-url", "https://github.com/owner/repo", "--json"))
          assertTrue(
            result.isRight,
            result.toOption.get.json == true
          )
        },
        test("parses --json flag with --local-path") {
          val result = CliArgs.parse(List("--local-path", "/path", "--json"))
          assertTrue(
            result.isRight,
            result.toOption.get.json == true
          )
        },
        test("--json can appear before other args") {
          val result = CliArgs.parse(List("--json", "--local-path", "/path"))
          assertTrue(
            result.isRight,
            result.toOption.get.json == true
          )
        },
        test("rejects empty arguments") {
          val result = CliArgs.parse(List.empty)
          assertTrue(result.isLeft)
        },
        test("rejects unknown flags") {
          val result = CliArgs.parse(List("--unknown", "value"))
          assertTrue(result.isLeft)
        },
        test("rejects non-GitHub URL as bare argument") {
          val result = CliArgs.parse(List("https://gitlab.com/owner/repo"))
          assertTrue(result.isLeft)
        },
        test("rejects --repo-url with invalid GitHub URL") {
          val result = CliArgs.parse(List("--repo-url", "https://gitlab.com/owner/repo"))
          assertTrue(result.isLeft)
        }
      ),
      suite("--html flag")(
        test("--html without path sets htmlOut to Some(\"\")") {
          val result = CliArgs.parse(List("--local-path", "/tmp/repo", "--html"))
          assertTrue(result.isRight, result.toOption.get.htmlOut == Some(""))
        },
        test("--html with explicit path sets htmlOut to Some(path)") {
          val result = CliArgs.parse(List("--local-path", "/tmp/repo", "--html", "out.html"))
          assertTrue(result.isRight, result.toOption.get.htmlOut == Some("out.html"))
        },
        test("no --html flag leaves htmlOut as None") {
          val result = CliArgs.parse(List("--local-path", "/tmp/repo"))
          assertTrue(result.isRight, result.toOption.get.htmlOut == None)
        },
        test("--html can appear before --local-path") {
          val result = CliArgs.parse(List("--html", "report.html", "--local-path", "/tmp/repo"))
          assertTrue(result.isRight, result.toOption.get.htmlOut == Some("report.html"))
        },
        test("--html and --json can be combined") {
          val result = CliArgs.parse(List("--local-path", "/tmp/repo", "--html", "--json"))
          assertTrue(result.isRight, result.toOption.get.htmlOut == Some(""), result.toOption.get.json == true)
        }
      )
    )
