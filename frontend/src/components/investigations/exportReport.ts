import type { Investigation } from '../../types/api'

/** The report as Markdown, built in the browser from the API result; deterministic and AI statements stay labelled. */
export function reportToMarkdown(investigation: Investigation): string {
  const report = investigation.report
  if (!report) return ''
  const lines: string[] = []
  lines.push(`# ${report.title}`, '')
  lines.push(`Commit ${investigation.commitSha.slice(0, 7)} · ${report.status}${report.partialReason ? ` (${report.partialReason})` : ''} · read-only`, '')
  lines.push('## Executive abstract', '')
  for (const s of report.executiveAbstract.statements) lines.push(`- ${s.origin === 'AI' ? '[AI-written] ' : '[Deterministic] '}${s.text}`)
  lines.push('', `${report.executiveAbstract.deterministicFacts} deterministic facts · ${report.executiveAbstract.aiStatements} AI-written statements`, '')
  lines.push('## Priority ranking', '', `Model: ${report.priorityModel.formula}`, '')
  for (const p of report.priorities) {
    lines.push(`${p.rank}. **${p.title}** (${p.severity}, score ${p.score}/${p.maxScore}, ${p.area})`)
    if (p.evidence.filePath) lines.push(`   - Evidence: ${p.evidence.filePath}${p.evidence.line ? `:${p.evidence.line}` : ''}`)
    lines.push(`   - Remedy: ${p.remedy}`)
    if (p.aiNote) lines.push(`   - [AI-written] ${p.aiNote}`)
  }
  lines.push('', '## Specialists', '')
  for (const s of report.specialists) lines.push(`- ${String(s.number).padStart(2, '0')} ${s.title}: ${s.status}${s.summary ? ` - ${s.summary}` : ''}`)
  lines.push('', '## Uncertainty and static boundaries', '')
  for (const u of report.uncertainties) lines.push(`- ${u}`)
  lines.push('', '## Suggested verification (shown, never executed)', '')
  for (const n of report.nextSteps) lines.push(`- ${n.title}${n.command ? `: \`${n.command}\`` : ''} (${n.note})`)
  return lines.join('\n') + '\n'
}

function download(name: string, type: string, content: string): void {
  const blob = new Blob([content], { type })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = name
  link.click()
  URL.revokeObjectURL(url)
}

export function exportReport(investigation: Investigation, format: 'json' | 'md'): void {
  const base = `investigation-${investigation.type.toLowerCase()}-${investigation.commitSha.slice(0, 7)}`
  if (format === 'json') download(`${base}.json`, 'application/json', JSON.stringify(investigation.report, null, 2))
  else download(`${base}.md`, 'text/markdown', reportToMarkdown(investigation))
}
