package com.blindjudge.infrastructure.report

import com.blindjudge.domain.model.AIDetectionResult
import com.blindjudge.domain.model.DetectedMarker
import com.blindjudge.domain.model.DetectionLevel
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object HtmlReportRenderer:

  def renderSingle(result: AIDetectionResult, name: String, localPath: Option[Path] = None): String =
    val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    val pct = (result.overallScore * 100).round
    val color = scoreColor(result.overallScore)
    val label = scoreLabel(result.overallScore)
    val confPct = (result.confidence * 100).round
    val expl = escHtml(result.explanation)

    val levelsHtml = renderLevelBars(result.levelScores)

    val markersHtml = result.markers
      .map { m =>
        val mp = (m.aiProbability * 100).round
        val mc = scoreColor(m.aiProbability)
        val ev = escHtml(m.evidence.split("; ").take(2).mkString("; "))
        s"""<tr class="border-b border-slate-700/50">
          <td class="py-2 px-3 font-mono text-slate-300 text-xs">${escHtml(m.id)}</td>
          <td class="py-2 px-3 text-slate-300 text-xs">${escHtml(m.name)}</td>
          <td class="py-2 px-3 text-center"><span style="color:$mc" class="font-medium text-xs">${mp}%</span></td>
          <td class="py-2 px-3 text-slate-400 text-xs font-mono">$ev</td>
        </tr>"""
      }
      .mkString("\n")

    val filesHtml = result.perFileResults.zipWithIndex
      .map { (f, idx) =>
        val fp = (f.score * 100).round
        val fc = scoreColor(f.score)
        val fms =
          f.markers.take(4).map(m => s"""<span class="font-mono text-slate-300 text-xs">${m.id}</span>""").mkString(" ")
        val lines = readFileLines(localPath, f.fileName)
        val hot = hotLines(f.markers)
        val hasCode = lines.nonEmpty
        val hotBadge = if hot.nonEmpty then s"""<span class="text-red-400 text-xs">${hot.size} строк</span>""" else ""
        val codeHtml =
          if !hasCode then ""
          else
            val linesHtml = lines.zipWithIndex
              .map { (line, i) =>
                val ln = i + 1
                val cls = if hot.contains(ln) then " hot" else ""
                val safe = line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                s"""<div class="code-line$cls" id="fl${idx}_$ln"><span class="ln">$ln</span><span>$safe</span></div>"""
              }
              .mkString("\n")
            val firstHot = if hot.nonEmpty then s"fl${idx}_${hot.min}" else ""
            s"""<div class="code-pre" id="code-$idx" style="display:none" data-first-hot="$firstHot">
              <div class="code-fname">${escHtml(f.fileName)}</div>
              $linesHtml
             </div>"""
        val arrow = if hasCode then s"""<span class="arrow text-slate-500 text-xs" id="arrow-$idx">▶</span>""" else ""
        val clickAttr = if hasCode then s"""onclick="toggleCode($idx)" style="cursor:pointer" """ else ""
        s"""<div class="file-block border-b border-slate-700/40">
          <div class="flex items-center gap-3 py-2 hover:bg-slate-700/20" $clickAttr>
            <span class="text-slate-300 text-xs font-mono flex-1">${escHtml(f.fileName)}</span>
            $hotBadge $fms
            <div class="w-20 bg-slate-700 rounded-full overflow-hidden h-1.5 flex-shrink-0">
              <div style="width:${fp}%;background:$fc;height:100%"></div>
            </div>
            <span class="text-xs font-mono w-9 text-right flex-shrink-0" style="color:$fc">${fp}%</span>
            $arrow
          </div>
          $codeHtml
        </div>"""
      }
      .mkString("\n")

    s"""<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>BlindJudge — ${escHtml(name)}</title>
<style>
$utilityCss
  body { background: #0f172a; color: #e2e8f0; font-family: 'Inter', system-ui, sans-serif; }
  .card { background: #1e293b; border: 1px solid #334155; border-radius: 12px; }
  ::-webkit-scrollbar { width: 6px; height: 6px; }
  ::-webkit-scrollbar-track { background: #1e293b; }
  ::-webkit-scrollbar-thumb { background: #475569; border-radius: 3px; }
  $codeViewerCss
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
      <h1 class="text-2xl font-semibold text-white">BlindJudge</h1>
      <p class="text-slate-400 mt-1 text-sm">Детектор AI-кода · Отчёт от $ts</p>
    </div>
  </div>

  <!-- Score banner -->
  <div class="card p-6 mb-6 flex items-center gap-8">
    <div class="text-center">
      <div class="text-6xl font-semibold tabular-nums" style="color:$color">${pct}%</div>
      <div class="text-slate-400 text-sm mt-1">$label</div>
    </div>
    <div class="flex-1">
      <h2 class="text-2xl font-medium text-white font-mono mb-1">${escHtml(name)}</h2>
      <div class="text-slate-400 text-sm mb-1">
        Уверенность: <span class="text-slate-200">${confPct}%</span>
      </div>
      <div class="text-slate-400 text-sm">$expl</div>
    </div>
  </div>

  <div class="grid grid-cols-2 gap-6 mb-6">
    <!-- Level scores -->
    <div class="card p-5">
      <h3 class="text-slate-400 text-sm font-medium mb-4">Уровни детекции</h3>
      $levelsHtml
    </div>
    <!-- Per-file -->
    <div class="card p-5">
      <h3 class="text-slate-400 text-sm font-medium mb-4">По файлам</h3>
      ${if filesHtml.isEmpty then """<div class="text-slate-500 text-xs">Нет данных</div>""" else filesHtml}
    </div>
  </div>

  <!-- Markers table -->
  ${if markersHtml.isEmpty then "" else s"""<div class="card overflow-hidden mb-6">
    <div class="p-4 border-b border-slate-700">
      <h3 class="text-slate-400 text-sm font-medium">Сработавшие маркеры</h3>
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
  </div>"""}

</div>
</body>
</html>"""

  def renderBatch(results: Vector[(String, AIDetectionResult)], rootPath: Path): String =
    val ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
    val total = results.size
    val high = results.count(_._2.overallScore >= 0.70)
    val med = results.count(r => r._2.overallScore >= 0.40 && r._2.overallScore < 0.70)
    val low = results.count(_._2.overallScore < 0.40)

    val dataEntries = results
      .map { (name, r) =>
        val levelsJson =
          r.levelScores.toSeq.sortBy(_._1.index).map { (k, v) => s""""${k.index}": $v""" }.mkString("{", ", ", "}")
        val markersJson = r.markers.take(5).map(m => s""""${escJs(escHtml(m.id))}"""").mkString("[", ", ", "]")
        val detailsJson = r.markers
          .map { m =>
            s"""{"id":"${escJs(escHtml(m.id))}","name":"${escJs(
                escHtml(m.name)
              )}","prob":${m.aiProbability},"evidence":"${escJs(escHtml(m.evidence))}"}"""
          }
          .mkString("[", ",", "]")
        val subPath = Some(rootPath.resolve(name))
        val filesJson = r.perFileResults
          .map { f =>
            val lines = readFileLines(subPath, f.fileName)
            val linesJson =
              if lines.isEmpty then "[]"
              else
                lines
                  .map(l => "\"" + escJs(l.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")) + "\"")
                  .mkString("[", ",", "]")
            val fMarkersJson = f.markers
              .map { m =>
                s"""{"id":"${escJs(escHtml(m.id))}","evidence":"${escJs(escHtml(m.evidence))}"}"""
              }
              .mkString("[", ",", "]")
            s"""{"name":"${escJs(
                escHtml(f.fileName)
              )}","score":${f.score},"lines":$linesJson,"markers":$fMarkersJson}"""
          }
          .mkString("[", ",", "]")
        s"""{"name":"${escJs(
            escHtml(name)
          )}","score":${r.overallScore},"confidence":${r.confidence},"explanation":"${escJs(
            escHtml(r.explanation)
          )}","levels":$levelsJson,"markers":$markersJson,"markerDetails":$detailsJson,"files":$filesJson}"""
      }
      .mkString(",\n")

    s"""<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>BlindJudge — Отчёт</title>
<style>
$utilityCss
  body { background: #0f172a; color: #e2e8f0; font-family: 'Inter', system-ui, sans-serif; }
  .card { background: #1e293b; border: 1px solid #334155; border-radius: 12px; }
  tr { transition: background 0.15s; }
  tr:hover td { background: #273449 !important; }
  .badge { font-size: 13px; font-weight: 500; }
  .sort-btn { cursor: pointer; user-select: none; }
  .sort-btn:hover { color: #60a5fa; }
  ::-webkit-scrollbar { width: 6px; height: 6px; }
  ::-webkit-scrollbar-track { background: #1e293b; }
  ::-webkit-scrollbar-thumb { background: #475569; border-radius: 3px; }
  .progress-bar { height: 6px; border-radius: 3px; transition: width 0.4s ease; }
  .marker-chip { display: inline-block; color: #94a3b8; font-size: 12px;
                  font-family: ui-monospace, monospace; margin-right: 8px; }
  $codeViewerCss
  .code-viewer { margin-top:4px; margin-bottom:8px; }
  .file-block .arrow { transition: transform 0.15s; }
</style>
</head>
<body class="min-h-screen p-6">

<div class="max-w-7xl mx-auto">

  <!-- Header -->
  <div class="flex items-center justify-between mb-8">
    <div>
      <h1 class="text-2xl font-semibold text-white">BlindJudge</h1>
      <p class="text-slate-400 mt-1 text-sm">Детектор AI-кода · Отчёт от $ts</p>
    </div>
    <button onclick="exportCSV()"
      class="flex items-center gap-2 px-4 py-2 bg-slate-700 hover:bg-slate-600 text-slate-200 rounded-lg text-sm font-medium transition-colors">
      ↓ Экспорт CSV
    </button>
  </div>

  <!-- Summary -->
  <div class="flex flex-wrap items-start gap-x-12 gap-y-4 mb-8">
    <div>
      <div class="text-slate-400 text-sm mb-1">Высокий риск</div>
      <div class="text-3xl font-medium text-red-400 tabular-nums">$high</div>
    </div>
    <div>
      <div class="text-slate-400 text-sm mb-1">Средний</div>
      <div class="text-3xl font-medium text-slate-200 tabular-nums">$med</div>
    </div>
    <div>
      <div class="text-slate-400 text-sm mb-1">Низкий</div>
      <div class="text-3xl font-medium text-slate-200 tabular-nums">$low</div>
    </div>
    <div>
      <div class="text-slate-400 text-sm mb-1">Всего работ</div>
      <div class="text-3xl font-medium text-slate-400 tabular-nums">$total</div>
    </div>
  </div>

  <!-- Table -->
  <div class="card overflow-hidden">
    <div class="p-4 border-b border-slate-700 flex items-center gap-3">
      <input id="search" type="text" placeholder="Поиск по папке"
        onkeyup="filterTable()"
        class="bg-slate-700 border border-slate-600 rounded-lg px-3 py-2 text-sm text-slate-200 placeholder-slate-500 focus:outline-none focus:border-blue-500 w-72"/>
      <span class="text-slate-500 text-sm ml-auto">Нажмите на строку, чтобы открыть подробности</span>
    </div>
    <div class="overflow-x-auto">
      <table class="w-full text-sm" id="mainTable">
        <thead>
          <tr class="text-slate-400 text-sm font-medium border-b border-slate-700">
            <th class="px-5 py-3 text-left sort-btn" onclick="sortTable('name')">Папка ↕</th>
            <th class="px-5 py-3 text-left sort-btn" onclick="sortTable('score')">Оценка ↕</th>
            <th class="px-5 py-3 text-left">Уровень</th>
            <th class="px-5 py-3 text-left">Маркеры</th>
          </tr>
        </thead>
        <tbody id="tableBody"></tbody>
      </table>
    </div>
  </div>

</div>

<!-- Detail Modal -->
<div id="modal" class="fixed inset-0 bg-black/70 backdrop-blur-sm z-50 hidden flex items-center justify-center p-4"
     onclick="if(event.target===this)closeModal()">
  <div class="card w-full max-w-4xl max-h-[90vh] overflow-y-auto p-6 relative">
    <button onclick="closeModal()"
      class="absolute top-4 right-4 text-slate-400 hover:text-white text-xl leading-none">&times;</button>
    <div id="modalContent"></div>
  </div>
</div>

<script>
const DATA = [$dataEntries];

let sortKey = 'score';
let sortDir = -1;

function buildRows(data) {
  const tbody = document.getElementById('tableBody');
  tbody.innerHTML = '';
  data.forEach(r => {
    const pct = Math.round(r.score * 100);
    const color = r.score >= 0.70 ? '#ef4444' : r.score >= 0.40 ? '#f59e0b' : '#22c55e';
    const label = r.score >= 0.70 ? 'Высокий' : r.score >= 0.40 ? 'Средний' : 'Низкий';
    const labelColor = r.score >= 0.70 ? 'text-red-300' : 'text-slate-400';
    const markers = (r.markers || []).slice(0, 5).map(m => '<span class="marker-chip">' + m + '</span>').join('');
    const tr = document.createElement('tr');
    tr.style.cursor = 'pointer';
    tr.innerHTML =
      '<td style="background:#1e293b" class="px-5 py-3 font-mono text-slate-200">' + r.name + '</td>' +
      '<td style="background:#1e293b" class="px-5 py-3">' +
        '<div class="flex items-center gap-3">' +
          '<div class="w-24 bg-slate-700 rounded-full overflow-hidden">' +
            '<div class="progress-bar" style="width:' + pct + '%;background:' + color + '"></div>' +
          '</div>' +
          '<span class="font-medium tabular-nums" style="color:' + color + '">' + pct + '%</span>' +
        '</div>' +
      '</td>' +
      '<td style="background:#1e293b" class="px-5 py-3"><span class="badge ' + labelColor + '">' + label + '</span></td>' +
      '<td style="background:#1e293b" class="px-5 py-3">' + markers + '</td>';
    tr.onclick = () => openModal(r);
    tbody.appendChild(tr);
  });
}

function sortTable(key) {
  if (sortKey === key) sortDir *= -1;
  else { sortKey = key; sortDir = -1; }
  const sorted = [...DATA].sort((a, b) => {
    const va = key === 'score' ? a.score : (a[key] || '').toString();
    const vb = key === 'score' ? b.score : (b[key] || '').toString();
    return va < vb ? -sortDir : va > vb ? sortDir : 0;
  });
  buildRows(sorted);
}

function filterTable() {
  const q = document.getElementById('search').value.toLowerCase();
  const filtered = DATA.filter(r => r.name.toLowerCase().includes(q));
  buildRows(filtered);
}

function openModal(r) {
  const pct = Math.round(r.score * 100);
  const color = r.score >= 0.70 ? '#ef4444' : r.score >= 0.40 ? '#f59e0b' : '#22c55e';
  const levelNames = {1:'Лексический',2:'Синтаксический',3:'Структурный',4:'Статистический'};
  const levelBarColor = '#94a3b8';

  const levelsHtml = Object.entries(r.levels || {}).map(([k,v]) => {
    const lp = Math.round(v * 100);
    const name = levelNames[k] || k;
    const col = levelBarColor;
    return '<div class="flex items-center gap-3 mb-2">' +
      '<span class="text-slate-400 text-xs w-28">' + name + '</span>' +
      '<div class="flex-1 bg-slate-700 rounded-full overflow-hidden h-2">' +
        '<div style="width:' + lp + '%;background:' + col + ';height:100%;border-radius:3px"></div>' +
      '</div>' +
      '<span class="text-xs font-mono w-10 text-right" style="color:' + col + '">' + lp + '%</span>' +
    '</div>';
  }).join('');

  const markersHtml = (r.markerDetails || []).map(m =>
    '<tr class="border-b border-slate-700/50">' +
      '<td class="py-2 px-3 font-mono text-slate-300 text-xs">' + m.id + '</td>' +
      '<td class="py-2 px-3 text-slate-300 text-xs">' + m.name + '</td>' +
      '<td class="py-2 px-3 text-center">' +
        '<span style="color:' + (m.prob >= 0.7 ? '#ef4444' : m.prob >= 0.4 ? '#f59e0b' : '#22c55e') + '" class="font-medium text-xs">' + Math.round(m.prob*100) + '%</span>' +
      '</td>' +
      '<td class="py-2 px-3 text-slate-400 text-xs font-mono">' + (m.evidence || '') + '</td>' +
    '</tr>'
  ).join('');

  const hotLineRe = /:(\\d+)[\\s;,]/g;
  // Длинные пути различаются только в конце, поэтому показываем папку и имя файла
  const shortName = n => { const s = n.split('/'); return s.length > 3 ? '…/' + s.slice(-2).join('/') : n; };
  const filesHtml = (r.files || []).map((f, fi) => {
    const fp = Math.round(f.score * 100);
    const fc = f.score >= 0.70 ? '#ef4444' : f.score >= 0.40 ? '#f59e0b' : '#22c55e';
    const hasCode = f.lines && f.lines.length > 0;
    const hotSet = new Set();
    (f.markers || []).forEach(m => {
      let match; const re = new RegExp(':(\\\\d+)[\\\\s;,]', 'g');
      while ((match = re.exec(m.evidence)) !== null) hotSet.add(parseInt(match[1]));
    });
    const clickAttr = hasCode ? ' onclick="toggleBatchCode(\\'' + r.name + '_' + fi + '\\')" style="cursor:pointer"' : '';
    const arrow = hasCode ? '<span class="arrow text-slate-500 text-xs" id="barrow-' + r.name + '_' + fi + '">▶</span>' : '';
    let codeBlock = '';
    if (hasCode) {
      const linesHtml = f.lines.map((line, i) => {
        const ln = i + 1;
        const cls = hotSet.has(ln) ? ' hot' : '';
        return '<div class="code-line' + cls + '"><span class="ln">' + ln + '</span><span>' + line + '</span></div>';
      }).join('\\n');
      codeBlock = '<div class="code-viewer" id="bcode-' + r.name + '_' + fi + '" style="display:none">' +
        '<div class="code-fname">' + f.name + '</div>' +
        '<div class="code-pre">' + linesHtml + '</div></div>';
    }
    return '<div class="file-block border-b border-slate-700/40">' +
      '<div class="flex items-center gap-3 py-2 hover:bg-slate-700/20"' + clickAttr + '>' +
        '<span class="text-slate-300 text-xs font-mono truncate flex-1" title="' + f.name + '">' + shortName(f.name) + '</span>' +
        '<div class="w-20 bg-slate-700 rounded-full overflow-hidden h-1.5 flex-shrink-0">' +
          '<div style="width:' + fp + '%;background:' + fc + ';height:100%"></div>' +
        '</div>' +
        '<span class="text-xs font-mono w-9 text-right flex-shrink-0" style="color:' + fc + '">' + fp + '%</span>' +
        arrow +
      '</div>' + codeBlock +
    '</div>';
  }).join('');

  document.getElementById('modalContent').innerHTML =
    '<div class="flex items-start gap-6 mb-6">' +
      '<div>' +
        '<h2 class="text-2xl font-medium text-white mb-1 font-mono">' + r.name + '</h2>' +
        '<div class="text-slate-400 text-sm">Уверенность: <span class="text-slate-200">' + Math.round((r.confidence||0)*100) + '%</span></div>' +
        '<div class="text-slate-400 text-sm mt-1">' + (r.explanation || '') + '</div>' +
      '</div>' +
      '<div class="ml-auto text-center">' +
        '<div class="text-6xl font-semibold tabular-nums" style="color:' + color + '">' + pct + '%</div>' +
        '<div class="text-slate-400 text-xs mt-1">' + (r.score >= 0.70 ? 'Высокий риск' : r.score >= 0.40 ? 'Средний риск' : 'Низкий риск') + '</div>' +
      '</div>' +
    '</div>' +
    '<div class="grid grid-cols-2 gap-6 mb-6">' +
      '<div><h3 class="text-slate-400 text-sm font-medium mb-3">Уровни детекции</h3>' +
        (levelsHtml || '<div class="text-slate-500 text-xs">Нет данных</div>') + '</div>' +
      '<div><h3 class="text-slate-400 text-sm font-medium mb-3">По файлам</h3>' +
        (filesHtml || '<div class="text-slate-500 text-xs">Нет данных</div>') + '</div>' +
    '</div>' +
    (markersHtml ? '<h3 class="text-slate-400 text-sm font-medium mb-2">Сработавшие маркеры</h3>' +
      '<div class="overflow-x-auto rounded-lg border border-slate-700"><table class="w-full text-sm">' +
        '<thead><tr class="text-slate-500 text-xs border-b border-slate-700">' +
          '<th class="py-2 px-3 text-left">ID</th><th class="py-2 px-3 text-left">Название</th>' +
          '<th class="py-2 px-3 text-center">Вероятность</th><th class="py-2 px-3 text-left">Evidence</th>' +
        '</tr></thead><tbody>' + markersHtml + '</tbody></table></div>' : '');

  document.getElementById('modal').classList.remove('hidden');
  document.getElementById('modal').classList.add('flex');
}

function closeModal() {
  document.getElementById('modal').classList.add('hidden');
  document.getElementById('modal').classList.remove('flex');
}

function toggleBatchCode(id) {
  const el = document.getElementById('bcode-' + id);
  const arrow = document.getElementById('barrow-' + id);
  if (!el) return;
  const isOpen = el.style.display !== 'none';
  el.style.display = isOpen ? 'none' : 'block';
  if (arrow) arrow.textContent = isOpen ? '▶' : '▼';
  if (!isOpen) {
    const hotEl = el.querySelector('.code-line.hot');
    if (hotEl) setTimeout(() => hotEl.scrollIntoView({ block: 'center', behavior: 'smooth' }), 30);
  }
}

document.addEventListener('keydown', e => { if (e.key === 'Escape') closeModal(); });

function exportCSV() {
  const header = ['Папка','Оценка, %','Уровень','Маркеры'];
  const rows = DATA.map(r => [
    r.name,
    Math.round(r.score * 100),
    r.score >= 0.70 ? 'Высокий' : r.score >= 0.40 ? 'Средний' : 'Низкий',
    (r.markers || []).join(' ')
  ]);
  const csv = [header, ...rows].map(r => r.map(v => '"' + v + '"').join(',')).join('\\n');
  const a = document.createElement('a');
  a.href = 'data:text/csv;charset=utf-8,\\uFEFF' + encodeURIComponent(csv);
  a.download = 'blindjudge_report.csv';
  a.click();
}

const sorted = [...DATA].sort((a,b) => b.score - a.score);
buildRows(sorted);
</script>
</body>
</html>"""

  private val LevelNames = Map(
    DetectionLevel.Lexical -> "Лексический",
    DetectionLevel.Syntactic -> "Синтаксический",
    DetectionLevel.Structural -> "Структурный",
    DetectionLevel.Statistical -> "Статистический"
  )
  private val LevelBarColor = "#94a3b8"

  private def scoreColor(score: Double): String =
    if score >= 0.70 then "#ef4444" else if score >= 0.40 then "#f59e0b" else "#22c55e"

  private def scoreLabel(score: Double): String =
    if score >= 0.70 then "Высокий риск" else if score >= 0.40 then "Средний риск" else "Низкий риск"

  private def renderLevelBars(levelScores: Map[DetectionLevel, Double]): String =
    levelScores.toSeq
      .sortBy(_._1.index)
      .map { (k, v) =>
        val lp = (v * 100).round
        val lname = LevelNames.getOrElse(k, k.toString)
        val lcol = LevelBarColor
        s"""<div class="flex items-center gap-3 mb-2">
          <span class="text-slate-400 text-xs w-28">$lname</span>
          <div class="flex-1 bg-slate-700 rounded-full overflow-hidden h-2">
            <div style="width:${lp}%;background:$lcol;height:100%;border-radius:3px"></div>
          </div>
          <span class="text-xs font-mono w-10 text-right" style="color:$lcol">${lp}%</span>
        </div>"""
      }
      .mkString("\n")

  // Только используемые утилиты: отчёт должен открываться без интернета
  private val utilityCss: String =
    """*,::before,::after { box-sizing:border-box; border:0 solid #334155; }
  body,h1,h2,h3,p { margin:0; } table { border-collapse:collapse; } th { font-weight:inherit; text-align:inherit; }
  button,input { font:inherit; color:inherit; background:none; }
  .absolute{position:absolute} .relative{position:relative} .fixed{position:fixed} .inset-0{inset:0}
  .top-4{top:1rem} .right-4{right:1rem} .z-50{z-index:50}
  .flex{display:flex} .grid{display:grid} .hidden{display:none}
  .flex-1{flex:1 1 0%} .flex-shrink-0{flex-shrink:0} .flex-wrap{flex-wrap:wrap}
  .grid-cols-2{grid-template-columns:repeat(2,minmax(0,1fr))}
  .gap-2{gap:.5rem} .gap-3{gap:.75rem} .gap-6{gap:1.5rem} .gap-8{gap:2rem} .gap-x-12{column-gap:3rem} .gap-y-4{row-gap:1rem}
  .items-center{align-items:center} .items-end{align-items:flex-end} .items-start{align-items:flex-start}
  .justify-between{justify-content:space-between} .justify-center{justify-content:center}
  .backdrop-blur-sm{backdrop-filter:blur(4px)} .bg-black\/70{background:rgba(0,0,0,.7)}
  .bg-slate-700{background:#334155} .bg-slate-800\/50{background:rgba(30,41,59,.5)}
  .border{border-width:1px} .border-b{border-bottom-width:1px}
  .border-slate-600{border-color:#475569} .border-slate-700{border-color:#334155}
  .border-slate-700\/40{border-color:rgba(51,65,85,.4)} .border-slate-700\/50{border-color:rgba(51,65,85,.5)}
  .focus\:border-blue-500:focus{border-color:#3b82f6} .focus\:outline-none:focus{outline:2px solid transparent}
  .hover\:bg-slate-600:hover{background:#475569} .hover\:bg-slate-700\/20:hover{background:rgba(51,65,85,.2)}
  .hover\:text-white:hover{color:#fff}
  .font-medium{font-weight:500} .font-semibold{font-weight:600}
  .font-mono{font-family:ui-monospace,SFMono-Regular,Menlo,Consolas,monospace}
  .h-1\.5{height:.375rem} .h-2{height:.5rem} .leading-none{line-height:1}
  .max-h-\[90vh\]{max-height:90vh} .max-w-4xl{max-width:56rem} .max-w-7xl{max-width:80rem} .min-h-screen{min-height:100vh}
  .mb-1{margin-bottom:.25rem} .mb-2{margin-bottom:.5rem} .mb-3{margin-bottom:.75rem} .mb-4{margin-bottom:1rem}
  .mb-6{margin-bottom:1.5rem} .mb-8{margin-bottom:2rem} .mt-1{margin-top:.25rem}
  .ml-auto{margin-left:auto} .mx-auto{margin-left:auto;margin-right:auto}
  .overflow-hidden{overflow:hidden} .overflow-x-auto{overflow-x:auto} .overflow-y-auto{overflow-y:auto}
  .p-4{padding:1rem} .p-5{padding:1.25rem} .p-6{padding:1.5rem}
  .px-3{padding-left:.75rem;padding-right:.75rem} .px-4{padding-left:1rem;padding-right:1rem}
  .px-5{padding-left:1.25rem;padding-right:1.25rem} .py-2{padding-top:.5rem;padding-bottom:.5rem}
  .py-3{padding-top:.75rem;padding-bottom:.75rem}
  .placeholder-slate-500::placeholder{color:#64748b}
  .rounded-full{border-radius:9999px} .rounded-lg{border-radius:.5rem}
  .tabular-nums{font-variant-numeric:tabular-nums}
  .text-xs{font-size:.75rem;line-height:1rem} .text-sm{font-size:.875rem;line-height:1.25rem}
  .text-xl{font-size:1.25rem;line-height:1.75rem} .text-2xl{font-size:1.5rem;line-height:2rem}
  .text-3xl{font-size:1.875rem;line-height:2.25rem} .text-5xl{font-size:3rem;line-height:1}
  .text-6xl{font-size:3.75rem;line-height:1}
  .text-center{text-align:center} .text-left{text-align:left} .text-right{text-align:right}
  .text-red-300{color:#fca5a5} .text-red-400{color:#f87171} .text-slate-200{color:#e2e8f0}
  .text-slate-300{color:#cbd5e1} .text-slate-400{color:#94a3b8} .text-slate-500{color:#64748b} .text-white{color:#fff}
  .transition-colors{transition:color .15s,background-color .15s,border-color .15s}
  .truncate{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
  .w-9{width:2.25rem} .w-10{width:2.5rem} .w-20{width:5rem} .w-24{width:6rem} .w-28{width:7rem}
  .w-72{width:18rem} .w-full{width:100%}"""

  private val codeViewerCss: String =
    """.code-pre { background:#0d1117; border:1px solid #30363d; border-radius:0 0 8px 8px;
              overflow:auto; max-height:420px; font-size:12px; line-height:1.6;
              font-family:'JetBrains Mono','Fira Code',Consolas,monospace; }
  .code-fname { font-family:monospace; font-size:12px; color:#94a3b8; padding:5px 12px;
                background:#161b22; border:1px solid #30363d; border-bottom:none;
                border-radius:8px 8px 0 0; }
  .code-line { padding:0 12px; white-space:pre; display:flex; }
  .code-line.hot { background:rgba(239,68,68,0.15); border-left:3px solid #ef4444; }
  .code-line:not(.hot) { border-left:3px solid transparent; }
  .ln { color:#4b5563; user-select:none; min-width:3em; text-align:right; margin-right:16px; flex-shrink:0; }
  .code-line.hot .ln { color:#fca5a5; }"""

  private val hotLineRe = raw":(\d+)[\s;,]".r

  private def readFileLines(localPath: Option[Path], fileName: String, maxLines: Int = 600): Vector[String] =
    localPath
      .flatMap { root =>
        try
          val p = root.resolve(fileName)
          Option.when(Files.exists(p))(Files.readString(p).split("\\r?\\n", -1).toVector.take(maxLines))
        catch case _: Exception => None
      }
      .getOrElse(Vector.empty)

  private def hotLines(markers: List[DetectedMarker]): Set[Int] =
    markers.flatMap(m => hotLineRe.findAllMatchIn(m.evidence).map(_.group(1).toInt)).toSet

  private[report] def escHtml(s: String): String =
    s.replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&#39;")
      .replace("\n", " ")
      .replace("\r", "")

  private[report] def escJs(s: String): String =
    s.replace("\\", "\\\\")
      .replace("\"", "\\\"")
      .replace("\n", "\\n")
      .replace("\r", "")
      .replace("\u2028", "\\u2028")
      .replace("\u2029", "\\u2029")
      .replace("<", "\\u003c")
      .replace(">", "\\u003e")
