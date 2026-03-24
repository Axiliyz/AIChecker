package com.blindjudge

import com.blindjudge.application.service.AIDetectionService
import com.blindjudge.domain.error.DetectionError
import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.GitHubRepositoryUrl
import com.blindjudge.domain.model.RepositorySource
import com.blindjudge.infrastructure.ai_detection.JsonCodecs.given
import com.blindjudge.infrastructure.ai_detection.analysis.ScalaMetaAnalyzer
import com.blindjudge.infrastructure.ai_detection.git.GitMetadataReader
import com.blindjudge.infrastructure.ai_detection.git.RepositoryMaterializer
import com.blindjudge.infrastructure.ai_detection.git.RepositorySnapshotLoader
import com.blindjudge.infrastructure.ai_detection.rules.RuleCatalog
import com.blindjudge.infrastructure.config.AppConfig
import java.awt.Desktop
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import zio.Console
import zio.ExitCode
import zio.ZIO
import zio.ZIOAppDefault
import zio.json.*

object Boot extends ZIOAppDefault:
  private val config = AppConfig.load

  private val service =
    new AIDetectionService(
      repositoryMaterializer = new RepositoryMaterializer(config),
      snapshotLoader = new RepositorySnapshotLoader(config.analysis, new GitMetadataReader),
      scalaMetaAnalyzer = new ScalaMetaAnalyzer(config.analysis),
      rules = RuleCatalog.all,
      config = config
    )

  override def run =
    getArgs.map(_.toList).flatMap { args =>
      CliArgs.parse(args) match
        case Left(message) =>
          Console.printLineError(message + System.lineSeparator() + CliArgs.usage).orDie.as(ExitCode.failure)
        case Right(command) =>
          service
            .analyze(command.source)
            .flatMap { result =>
              val printEffect = Console.printLine(renderOutput(result, command.json)).orDie
              val htmlEffect = command.htmlOut match
                case None => ZIO.unit
                case Some(pathStr) =>
                  ZIO.attempt {
                    val ts        = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm"))
                    val outPath   = if pathStr.isEmpty then Path.of(s"report_$ts.html") else Path.of(pathStr)
                    val (name, localPath) = command.source match
                      case RepositorySource.Local(p)    => (p.getFileName.toString, Some(p))
                      case RepositorySource.GitHub(url) => (url.toString.split("/").lastOption.getOrElse("repo"), None)
                    Files.writeString(outPath, buildHtml(result, name, localPath))
                    val abs = outPath.toAbsolutePath
                    println(s"Report saved: $abs")
                    if Desktop.isDesktopSupported then Desktop.getDesktop.open(abs.toFile)
                  }.orDie
              printEffect *> htmlEffect
            }
            .as(ExitCode.success)
            .catchAll(error => Console.printLineError(renderError(error)).orDie.as(ExitCode.failure))
    }

  private def renderOutput(result: AIDetectionResult, asJson: Boolean): String =
    if asJson then result.toJsonPretty
    else
      val markers =
        if result.markers.isEmpty then "  - none"
        else result.markers.take(10).map(marker => s"  - ${marker.id}: ${marker.evidence}").mkString(System.lineSeparator())
      val perFile =
        if result.perFileResults.isEmpty then ""
        else
          val fileLines = result.perFileResults.map { fr =>
            val fm =
              if fr.markers.isEmpty then "    none"
              else fr.markers.take(5).map(m => s"    ${m.id} (${(m.aiProbability * 100).round}%): ${m.evidence}").mkString(System.lineSeparator())
            s"  ${fr.fileName}: ${(fr.score * 100).round}%${System.lineSeparator()}$fm"
          }.mkString(System.lineSeparator())
          s"${System.lineSeparator()}Per file:${System.lineSeparator()}$fileLines"
      s"""AI score: ${(result.overallScore * 100).round}%
         |Confidence: ${(result.confidence * 100).round}%
         |Likely model: ${result.mostLikelyModel.getOrElse("unknown")}
         |Explanation: ${result.explanation}
         |Level scores: ${result.levelScores.toSeq.sortBy(_._1).map { case (level, score) => s"$level=${"%.2f".format(score)}" }.mkString(", ")}
         |Markers:
         |$markers$perFile""".stripMargin

  private def renderError(error: DetectionError): String =
    s"Analysis failed: ${error.message}"

  // ---- HTML report --------------------------------------------------------

  private def esc(s: String): String =
    s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", "")

  private val hotLineRe = raw":(\d+)[\s;,]".r

  /** Reads up to maxLines lines from the file; returns empty vector if not found. */
  private def readFileLines(localPath: Option[Path], fileName: String, maxLines: Int = 600): Vector[String] =
    localPath.flatMap { root =>
      try
        val p = root.resolve(fileName)
        Option.when(Files.exists(p))(Files.readString(p).split("\\r?\\n", -1).toVector.take(maxLines))
      catch case _: Exception => None
    }.getOrElse(Vector.empty)

  /** Extracts 1-based line numbers referenced in marker evidence strings. */
  private def hotLines(markers: List[com.blindjudge.domain.model.DetectedMarker]): Set[Int] =
    markers.flatMap(m => hotLineRe.findAllMatchIn(m.evidence).map(_.group(1).toInt)).toSet

  private def buildHtml(result: AIDetectionResult, name: String, localPath: Option[Path] = None): String =
    val ts      = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    val pct     = (result.overallScore * 100).round
    val color   = if result.overallScore >= 0.70 then "#ef4444" else if result.overallScore >= 0.40 then "#f59e0b" else "#22c55e"
    val label   = if result.overallScore >= 0.70 then "Высокий риск" else if result.overallScore >= 0.40 then "Средний риск" else "Низкий риск"
    val model   = esc(result.mostLikelyModel.getOrElse("—"))
    val confPct = (result.confidence * 100).round
    val expl    = esc(result.explanation)

    val levelNames  = Map(1 -> "Lexical", 2 -> "Syntactic", 3 -> "Structural", 4 -> "Semantic", 5 -> "Statistical")
    val levelColors = Map(1 -> "#818cf8", 2 -> "#60a5fa", 3 -> "#34d399", 4 -> "#f472b6", 5 -> "#fb923c")
    val levelsHtml = result.levelScores.toSeq.sortBy(_._1).map { (k, v) =>
      val lp   = (v * 100).round
      val lname = levelNames.getOrElse(k, k.toString)
      val lcol  = levelColors.getOrElse(k, "#94a3b8")
      s"""<div class="flex items-center gap-3 mb-2">
          <span class="text-slate-400 text-xs w-24">$lname</span>
          <div class="flex-1 bg-slate-700 rounded-full overflow-hidden h-2">
            <div style="width:${lp}%;background:$lcol;height:100%;border-radius:3px"></div>
          </div>
          <span class="text-xs font-mono w-10 text-right" style="color:$lcol">${lp}%</span>
        </div>"""
    }.mkString("\n")

    val markersHtml = result.markers.map { m =>
      val mp = (m.aiProbability * 100).round
      val mc = if m.aiProbability >= 0.7 then "#ef4444" else if m.aiProbability >= 0.4 then "#f59e0b" else "#22c55e"
      val ev = esc(m.evidence.split("; ").take(2).mkString("; "))
      s"""<tr class="border-b border-slate-700/50">
          <td class="py-2 px-3 font-mono text-blue-300 text-xs">${m.id}</td>
          <td class="py-2 px-3 text-slate-300 text-xs">${esc(m.name)}</td>
          <td class="py-2 px-3 text-center"><span style="color:$mc" class="font-bold text-xs">${mp}%</span></td>
          <td class="py-2 px-3 text-slate-400 text-xs font-mono">$ev</td>
        </tr>"""
    }.mkString("\n")

    val filesHtml = result.perFileResults.zipWithIndex.map { (f, idx) =>
      val fp    = (f.score * 100).round
      val fc    = if f.score >= 0.70 then "#ef4444" else if f.score >= 0.40 then "#f59e0b" else "#22c55e"
      val fms   = f.markers.take(4).map(m => s"""<span class="font-mono text-blue-300 text-xs">${m.id}</span>""").mkString(" ")
      val lines = readFileLines(localPath, f.fileName)
      val hot   = hotLines(f.markers)
      val hasCode = lines.nonEmpty
      val hotBadge = if hot.nonEmpty then s"""<span class="text-red-400 text-xs">${hot.size} строк</span>""" else ""
      val codeHtml =
        if !hasCode then ""
        else
          val linesHtml = lines.zipWithIndex.map { (line, i) =>
            val ln   = i + 1
            val cls  = if hot.contains(ln) then " hot" else ""
            val safe = line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            s"""<div class="code-line$cls" id="fl${idx}_$ln"><span class="ln">$ln</span><span>$safe</span></div>"""
          }.mkString("\n")
          val firstHot = if hot.nonEmpty then s"fl${idx}_${hot.min}" else ""
          s"""<div class="code-pre" id="code-$idx" style="display:none" data-first-hot="$firstHot">
              <div class="code-fname">${esc(f.fileName)}</div>
              $linesHtml
             </div>"""
      val arrow = if hasCode then s"""<span class="arrow text-slate-500 text-xs" id="arrow-$idx">▶</span>""" else ""
      val clickAttr = if hasCode then s"""onclick="toggleCode($idx)" style="cursor:pointer" """ else ""
      s"""<div class="file-block border-b border-slate-700/40">
          <div class="flex items-center gap-3 py-2 hover:bg-slate-700/20" $clickAttr>
            <span class="text-slate-300 text-xs font-mono flex-1">${esc(f.fileName)}</span>
            $hotBadge $fms
            <div class="w-20 bg-slate-700 rounded-full overflow-hidden h-1.5 flex-shrink-0">
              <div style="width:${fp}%;background:$fc;height:100%"></div>
            </div>
            <span class="text-xs font-mono w-9 text-right flex-shrink-0" style="color:$fc">${fp}%</span>
            $arrow
          </div>
          $codeHtml
        </div>"""
    }.mkString("\n")

    s"""<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>BlindJudge — ${esc(name)}</title>
<script src="https://cdn.tailwindcss.com"></script>
<style>
  body { background: #0f172a; color: #e2e8f0; font-family: 'Inter', system-ui, sans-serif; }
  .card { background: #1e293b; border: 1px solid #334155; border-radius: 12px; }
  ::-webkit-scrollbar { width: 6px; height: 6px; }
  ::-webkit-scrollbar-track { background: #1e293b; }
  ::-webkit-scrollbar-thumb { background: #475569; border-radius: 3px; }
  .code-pre { background:#0d1117; border:1px solid #30363d; border-radius:0 0 8px 8px;
              overflow:auto; max-height:420px; font-size:12px; line-height:1.6;
              font-family:'JetBrains Mono','Fira Code',Consolas,monospace; }
  .code-fname { font-family:monospace; font-size:12px; color:#94a3b8; padding:5px 12px;
                background:#161b22; border:1px solid #30363d; border-bottom:none;
                border-radius:8px 8px 0 0; }
  .code-line { padding:0 12px; white-space:pre; display:flex; }
  .code-line.hot { background:rgba(239,68,68,0.15); border-left:3px solid #ef4444; }
  .code-line:not(.hot) { border-left:3px solid transparent; }
  .ln { color:#4b5563; user-select:none; min-width:3em; text-align:right; margin-right:16px; flex-shrink:0; }
  .code-line.hot .ln { color:#fca5a5; }
</style>
<script>
function toggleCode(idx) {
  const el = document.getElementById('code-' + idx);
  const arrow = document.getElementById('arrow-' + idx);
  const isOpen = el.style.display !== 'none';
  el.style.display = isOpen ? 'none' : 'block';
  if (arrow) arrow.textContent = isOpen ? '▶' : '▼';
  if (!isOpen) {
    const firstHotId = el.dataset.firstHot;
    if (firstHotId) {
      setTimeout(() => {
        const hotEl = document.getElementById(firstHotId);
        if (hotEl) hotEl.scrollIntoView({ block: 'center', behavior: 'smooth' });
      }, 30);
    }
  }
}
</script>
</head>
<body class="min-h-screen p-6">
<div class="max-w-4xl mx-auto">

  <div class="flex items-center justify-between mb-8">
    <div>
      <h1 class="text-3xl font-bold text-white tracking-tight">
        <span class="text-blue-400">Blind</span>Judge
      </h1>
      <p class="text-slate-400 mt-1 text-sm">Детектор AI-кода · Отчёт от $ts</p>
    </div>
  </div>

  <!-- Score banner -->
  <div class="card p-6 mb-6 flex items-center gap-8">
    <div class="text-center">
      <div class="text-7xl font-black" style="color:$color">${pct}%</div>
      <div class="text-slate-400 text-sm mt-1">$label</div>
    </div>
    <div class="flex-1">
      <h2 class="text-2xl font-bold text-white font-mono mb-1">${esc(name)}</h2>
      <div class="text-slate-400 text-sm mb-1">
        Модель: <span class="text-slate-200">$model</span>
        &nbsp;·&nbsp; Уверенность: <span class="text-slate-200">${confPct}%</span>
      </div>
      <div class="text-slate-400 text-sm">$expl</div>
    </div>
  </div>

  <div class="grid grid-cols-2 gap-6 mb-6">
    <!-- Level scores -->
    <div class="card p-5">
      <h3 class="text-slate-400 text-xs uppercase tracking-wider font-semibold mb-4">Уровни детекции</h3>
      $levelsHtml
    </div>
    <!-- Per-file -->
    <div class="card p-5">
      <h3 class="text-slate-400 text-xs uppercase tracking-wider font-semibold mb-4">По файлам</h3>
      ${if filesHtml.isEmpty then """<div class="text-slate-500 text-xs">Нет данных</div>""" else filesHtml}
    </div>
  </div>

  <!-- Markers table -->
  ${if markersHtml.isEmpty then "" else
    s"""<div class="card overflow-hidden mb-6">
    <div class="p-4 border-b border-slate-700">
      <h3 class="text-slate-400 text-xs uppercase tracking-wider font-semibold">Сработавшие маркеры</h3>
    </div>
    <div class="overflow-x-auto">
      <table class="w-full text-sm">
        <thead>
          <tr class="text-slate-500 text-xs border-b border-slate-700 bg-slate-800/50">
            <th class="py-2 px-3 text-left">ID</th>
            <th class="py-2 px-3 text-left">Название</th>
            <th class="py-2 px-3 text-center">Вероятность</th>
            <th class="py-2 px-3 text-left">Evidence</th>
          </tr>
        </thead>
        <tbody>$markersHtml</tbody>
      </table>
    </div>
  </div>"""
  }

</div>
</body>
</html>"""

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
