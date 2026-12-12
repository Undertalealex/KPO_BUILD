package org.build.analysis

// HTML-страницы, формируемые сервером: карточки отправок и аналитика по заданиям.
class HtmlViews(private val base: String) {

    fun assignmentsPage(assignments: List<AssignmentSummary>): String = page("Задания") {
        append("<h1>Задания</h1>")
        if (assignments.isEmpty()) {
            append("<p class=\"muted\">Проанализированных отправок пока нет. Отправьте работу через <code>POST $base/submissions</code>.</p>")
            return@page
        }
        append("<table><thead><tr><th>Задание</th><th class=\"num\">Студенты</th><th class=\"num\">Принято</th>")
        append("<th class=\"num\">Отправки</th><th></th></tr></thead><tbody>")
        for (a in assignments) {
            append("<tr><td><a href=\"${esc(a.viewUrl)}\">${esc(a.assignment)}</a></td>")
            append("<td class=\"num\">${a.students}</td><td class=\"num\">${a.passedStudents}</td>")
            append("<td class=\"num\">${a.submissions}</td>")
            append("<td><a href=\"${esc(a.reportUrl)}\">JSON</a></td></tr>")
        }
        append("</tbody></table>")
    }

    fun assignmentPage(report: AssignmentReport): String = page("${report.assignment} — отчёт о сборке") {
        append("<p class=\"crumbs\"><a href=\"$base/assignments/view\">Задания</a> / ${esc(report.assignment)}</p>")
        append("<h1>${esc(report.assignment)} ")
        append(if (report.allPassed) badge(true, "ВСЕ ПРИНЯТЫ") else badge(false, "ПРИНЯТЫ НЕ ВСЕ"))
        append("</h1>")
        append("<div class=\"tiles\">")
        tile("Студенты", report.totalStudents.toString())
        tile("Принято", report.passedStudents.toString())
        tile("Отклонено", report.rejectedStudents.toString())
        tile("Отправки", report.totalSubmissions.toString())
        append("</div>")

        val columns = report.students.flatMap { s -> s.latest.checks.map { it.name } }.distinct()
        append("<p class=\"muted\">Показана последняя попытка каждого студента. ✓ — проверка пройдена, ✗ — не пройдена.</p>")
        append("<div class=\"scroll\"><table><thead><tr><th>Студент</th><th class=\"num\">Попытка</th><th>Отправлено</th><th>Вердикт</th>")
        for (c in columns) append("<th class=\"check\" title=\"${esc(c)}\">${esc(shortName(c))}</th>")
        append("<th></th></tr></thead><tbody>")
        for (s in report.students) {
            val byName = s.latest.checks.associateBy { it.name }
            append("<tr><td>${esc(s.student)}</td>")
            append("<td class=\"num\">${s.latest.attempt} из ${s.attempts}</td>")
            append("<td>${esc(formatTime(s.latest.submittedAt))}</td>")
            append("<td>${badge(s.passed, verdictText(s.verdict))}</td>")
            for (c in columns) {
                val check = byName[c]
                append(
                    when {
                        check == null -> "<td class=\"check muted\" title=\"не проверялось\">–</td>"
                        check.passed -> "<td class=\"check ok\" title=\"${esc(check.details)}\">✓</td>"
                        else -> "<td class=\"check fail\" title=\"${esc(check.details)}\">✗</td>"
                    }
                )
            }
            append("<td><a href=\"$base/reports/${esc(s.latest.reportId)}/view\">подробнее</a></td></tr>")
        }
        append("</tbody></table></div>")
        append("<p class=\"muted\">Сформировано ${esc(formatTime(report.generatedAt))} · ")
        append("<a href=\"$base/assignments/${esc(report.assignment)}/report\">JSON</a></p>")
    }

    fun reportPage(report: BuildReport, history: List<BuildReport>): String =
        page("${report.student} · ${report.assignment} · попытка ${report.attempt}") {
            append("<p class=\"crumbs\"><a href=\"$base/assignments/view\">Задания</a> / ")
            append("<a href=\"$base/assignments/${esc(report.assignment)}/report/view\">${esc(report.assignment)}</a> / ")
            append("${esc(report.student)}</p>")
            append("<h1>Карточка отправки ${badge(report.passed, verdictText(report.verdict))}</h1>")
            append("<dl class=\"record\">")
            field("Студент", esc(report.student))
            field("Задание", esc(report.assignment))
            field("Попытка", "${report.attempt}")
            field("Отправлено", esc(formatTime(report.submittedAt)))
            field("Проанализировано", esc(formatTime(report.analyzedAt)))
            field("Артефакт", "<a href=\"${esc(report.fileUrl)}\">${esc(report.fileName)}</a>")
            field("Идентификатор отправки", "<code>${esc(report.submissionId)}</code>")
            field("Статус отчёта", esc(statusText(report.status)))
            field("Итог", esc(report.summary))
            append("</dl>")

            append("<h2>Проверки</h2><table><thead><tr><th>Проверка</th><th>Результат</th><th>Подробности</th></tr></thead><tbody>")
            for (c in report.checks) {
                append("<tr><td>${esc(c.name)}</td><td>${badge(c.passed, if (c.passed) "ПРОЙДЕНА" else "НЕ ПРОЙДЕНА")}</td>")
                append("<td>${esc(c.details)}</td></tr>")
            }
            append("</tbody></table>")

            if (history.size > 1) {
                append("<h2>Все попытки: ${esc(report.student)}</h2>")
                append("<table><thead><tr><th class=\"num\">Попытка</th><th>Отправлено</th><th>Вердикт</th><th>Итог</th></tr></thead><tbody>")
                for (h in history.sortedByDescending { it.attempt }) {
                    val current = if (h.reportId == report.reportId) " class=\"current\"" else ""
                    append("<tr$current><td class=\"num\"><a href=\"$base/reports/${esc(h.reportId)}/view\">#${h.attempt}</a></td>")
                    append("<td>${esc(formatTime(h.submittedAt))}</td><td>${badge(h.passed, verdictText(h.verdict))}</td>")
                    append("<td>${esc(h.summary)}</td></tr>")
                }
                append("</tbody></table>")
            }
        }

    private fun StringBuilder.tile(label: String, value: String) {
        append("<div class=\"tile\"><div class=\"value\">${esc(value)}</div><div class=\"label\">${esc(label)}</div></div>")
    }

    private fun StringBuilder.field(label: String, valueHtml: String) {
        append("<dt>${esc(label)}</dt><dd>$valueHtml</dd>")
    }

    private fun badge(ok: Boolean, text: String) =
        "<span class=\"badge ${if (ok) "ok" else "fail"}\">${esc(text)}</span>"

    private fun verdictText(verdict: Verdict) = if (verdict == Verdict.PASSED) "ПРИНЯТО" else "ОТКЛОНЕНО"

    private fun statusText(status: ReportStatus) = when (status) {
        ReportStatus.COMPLETED -> "ЗАВЕРШЁН"
        ReportStatus.INVALID_ARCHIVE -> "НЕКОРРЕКТНЫЙ АРХИВ"
    }

    private fun shortName(check: String): String = when (check) {
        "Архив является читаемым ZIP" -> "ZIP"
        "Общий размер исходных файлов больше 1 КБ" -> "src > 1 КБ"
        else -> check.removePrefix("Файл ").removePrefix("Каталог ").removeSuffix(" существует")
    }

    private fun formatTime(iso: String) = iso.replace('T', ' ').substringBefore('.').removeSuffix("Z") + " UTC"

    private fun page(title: String, body: StringBuilder.() -> Unit): String = buildString {
        append("<!doctype html><html lang=\"ru\"><head><meta charset=\"utf-8\">")
        append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
        append("<title>${esc(title)} · Build</title><style>$CSS</style></head><body><main>")
        body()
        append("</main></body></html>")
    }

    companion object {
        fun esc(s: String): String = buildString(s.length) {
            for (ch in s) when (ch) {
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '&' -> append("&amp;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }

        private val CSS = """
            :root { color-scheme: light dark; --bg:#f7f7f8; --fg:#1d1d1f; --muted:#6b6b72; --card:#fff; --line:#e3e3e8;
                    --ok:#1a7f37; --ok-bg:#e6f4ea; --fail:#c62828; --fail-bg:#fdecea; --accent:#2f5bd3; }
            @media (prefers-color-scheme: dark) {
              :root { --bg:#151517; --fg:#ececf0; --muted:#9a9aa3; --card:#1e1e22; --line:#33333a;
                      --ok:#5cc878; --ok-bg:#183322; --fail:#ff7b72; --fail-bg:#3a1d1b; --accent:#8ab4ff; } }
            * { box-sizing: border-box; }
            body { margin:0; background:var(--bg); color:var(--fg); font:15px/1.5 system-ui, -apple-system, "Segoe UI", sans-serif; }
            main { max-width: 1100px; margin: 0 auto; padding: 32px 24px 64px; }
            h1 { font-size: 26px; margin: 4px 0 20px; display:flex; gap:12px; align-items:center; flex-wrap:wrap; }
            h2 { font-size: 18px; margin: 32px 0 12px; }
            a { color: var(--accent); text-decoration: none; } a:hover { text-decoration: underline; }
            .crumbs, .muted { color: var(--muted); font-size: 13px; }
            .tiles { display:grid; grid-template-columns: repeat(auto-fit, minmax(140px, 1fr)); gap:12px; margin-bottom: 20px; }
            .tile { background:var(--card); border:1px solid var(--line); border-radius:10px; padding:14px 16px; }
            .tile .value { font-size: 26px; font-weight: 600; font-variant-numeric: tabular-nums; }
            .tile .label { color: var(--muted); font-size: 13px; }
            .scroll { overflow-x: auto; }
            table { width:100%; border-collapse: collapse; background:var(--card); border:1px solid var(--line); border-radius:10px; overflow:hidden; }
            th, td { padding: 9px 12px; border-bottom: 1px solid var(--line); text-align:left; vertical-align: top; }
            th { font-size: 12px; text-transform: uppercase; letter-spacing: .03em; color: var(--muted); font-weight: 600; white-space: nowrap; }
            tr:last-child td { border-bottom: none; }
            tr.current td { background: color-mix(in srgb, var(--accent) 10%, transparent); }
            .num { text-align:right; font-variant-numeric: tabular-nums; white-space: nowrap; }
            .check { text-align:center; font-weight:700; }
            td.ok { color: var(--ok); } td.fail { color: var(--fail); }
            .badge { display:inline-block; font-size:12px; font-weight:700; padding:2px 8px; border-radius:999px; letter-spacing:.03em; }
            .badge.ok { color:var(--ok); background:var(--ok-bg); } .badge.fail { color:var(--fail); background:var(--fail-bg); }
            dl.record { display:grid; grid-template-columns: max-content 1fr; gap: 6px 20px; background:var(--card);
                        border:1px solid var(--line); border-radius:10px; padding:16px 20px; margin:0; }
            dt { color: var(--muted); } dd { margin: 0; word-break: break-all; }
            code { font-family: ui-monospace, Consolas, monospace; font-size: 13px; }
        """.trimIndent()
    }
}
