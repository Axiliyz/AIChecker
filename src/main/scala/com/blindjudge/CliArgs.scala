package com.blindjudge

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

  def parse(args: List[String]): Either[String, Command] =
    @scala.annotation.tailrec
    def loop(
      rest:   List[String],
      json:   Boolean,
      html:   Option[String],
      source: Option[Either[String, RepositorySource]]
    ): Either[String, Command] =
      rest match
        case Nil =>
          source.getOrElse(Left("Missing --local-path or --repo-url"))
            .map(s => Command(s, json, html))
        case "--json" :: tail =>
          loop(tail, json = true, html, source)
        case "--html" :: tail =>
          val (path, remaining) = tail match
            case p :: r if !p.startsWith("--") => (p, r)
            case _                             => ("", tail)
          loop(remaining, json, html = Some(path), source)
        case "--local-path" :: path :: tail =>
          loop(tail, json, html, source = Some(Right(RepositorySource.Local(Path.of(path)))))
        case "--repo-url" :: url :: tail =>
          loop(tail, json, html, source = Some(GitHubRepositoryUrl.fromString(url).map(RepositorySource.GitHub.apply)))
        case url :: tail if url.startsWith("https://github.com/") =>
          loop(tail, json, html, source = Some(GitHubRepositoryUrl.fromString(url).map(RepositorySource.GitHub.apply)))
        case other :: _ =>
          Left(s"Unrecognized argument: $other")

    loop(args, json = false, html = None, source = None)
