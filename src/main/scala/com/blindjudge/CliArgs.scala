package com.blindjudge

import cats.data.StateT
import cats.instances.either.*
import cats.syntax.flatMap.*
import com.blindjudge.domain.model.GitHubRepositoryUrl
import com.blindjudge.domain.model.RepositorySource
import java.nio.file.Path

object CliArgs:
  final case class Command(source: RepositorySource, json: Boolean, htmlOut: Option[String])

  val usage: String =
    """Usage:
      |  java -jar blindjudge.jar --local-path C:/path/to/repo
      |  java -jar blindjudge.jar --repo-url https://github.com/owner/repo
      |  java -jar blindjudge.jar --local-path C:/path/to/repo --html
      |  java -jar blindjudge.jar --local-path C:/path/to/repo --html report.html
      |  java -jar blindjudge.jar --local-path C:/path/to/repo --json
      |Options:
      |  --repo-url <https://github.com/owner/repo>
      |  --local-path <path>
      |  --html [output.html]   generate HTML report (auto-named if no path given)
      |  --json                 print JSON instead of plain text""".stripMargin

  // State Monad: thread parsing state through argument processing without explicit parameter passing
  private case class ParseState(
    json:   Boolean,
    html:   Option[String],
    source: Option[RepositorySource]
  )
  private object ParseState:
    val empty: ParseState = ParseState(json = false, html = None, source = None)

  // Parser[A] = StateT[[A] =>> Either[String, A], ParseState, A]
  //   — Left short-circuits on unrecognised args or invalid URLs
  //   — State carries accumulated flags/source
  private type EitherStr[A] = Either[String, A]
  private type Parser[A]    = StateT[EitherStr, ParseState, A]

  private def setSource(source: RepositorySource): Parser[Unit] =
    StateT.modify[EitherStr, ParseState](_.copy(source = Some(source)))

  private def parseGitHubUrl(url: String): Parser[Unit] =
    StateT
      .liftF[EitherStr, ParseState, RepositorySource](
        GitHubRepositoryUrl.fromString(url).map(RepositorySource.GitHub.apply)
      )
      .flatMap(setSource)

  private def step(tokens: List[String]): Parser[Unit] = tokens match
    case Nil => StateT.pure(())

    case "--json" :: tail =>
      StateT.modify[EitherStr, ParseState](_.copy(json = true)) >> step(tail)

    case "--html" :: tail =>
      val (path, remaining) = tail match
        case p :: r if !p.startsWith("--") => (p, r)
        case _                             => ("", tail)
      StateT.modify[EitherStr, ParseState](_.copy(html = Some(path))) >> step(remaining)

    case "--local-path" :: path :: tail =>
      setSource(RepositorySource.Local(Path.of(path))) >> step(tail)

    case "--repo-url" :: url :: tail =>
      parseGitHubUrl(url) >> step(tail)

    case url :: tail if url.startsWith("https://github.com/") =>
      parseGitHubUrl(url) >> step(tail)

    case other :: _ =>
      StateT.liftF[EitherStr, ParseState, Unit](Left(s"Unrecognized argument: $other"))

  def parse(args: List[String]): Either[String, Command] =
    step(args).run(ParseState.empty).flatMap { case (state, _) =>
      state.source
        .toRight("Missing --local-path or --repo-url")
        .map(src => Command(src, state.json, state.html))
    }
