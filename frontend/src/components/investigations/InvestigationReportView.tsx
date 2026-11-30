import { useState } from 'react'
import { Link } from 'react-router'
import MarkdownText from '../ai/MarkdownText'
import { Badge, Button, Card, CopyButton, Icon, SeverityBadge, StatCard } from '../ui'
import { Accordion } from '../ui/Controls'
import { Notice } from '../ui/Layout'
import { formatDuration } from '../../lib/format'
import type { Investigation, InvestigationReport, PriorityItem, SpecialistSection } from '../../types/api'
import { SpecialistChip } from './common'
import { exportReport } from './exportReport'

const PAGE = 3

function Kpis({ report }: { report: InvestigationReport }) {
  const { vulnerabilities, coverage, findingsByCategory } = report.kpis
  const severities = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO']
  return (
    <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
      <StatCard
        label="Known vulnerabilities"
        value={vulnerabilities.status === 'CHECKED' ? String(vulnerabilities.vulnerable) : 'Not checked'}
        sub={vulnerabilities.note}
      />
      <StatCard label="Test coverage" value={coverage.status === 'AVAILABLE' ? `${coverage.linePercent}%` : 'Unavailable'} sub={coverage.note} />
      <div className="rounded-lg border border-line bg-surface p-3">
        <p className="font-mono text-label-sm uppercase tracking-wider text-muted">Findings by severity</p>
        <ul className="mt-1 space-y-1">
          {Object.entries(findingsByCategory).map(([category, counts]) => (
            <li key={category} className="flex flex-wrap items-baseline justify-between gap-2 text-body-sm">
              <span>{category.toLowerCase().replace('_', ' ')}</span>
              {counts === null ? (
                <span className="text-muted">Not analyzed</span>
              ) : (
                <span className="font-mono">{severities.filter((s) => counts[s]).map((s) => `${counts[s]} ${s.toLowerCase()}`).join(', ') || 'none found'}</span>
              )}
            </li>
          ))}
        </ul>
      </div>
    </div>
  )
}

function Abstract({ report }: { report: InvestigationReport }) {
  const { statements, deterministicFacts, aiStatements } = report.executiveAbstract
  return (
    <Card icon="overview" title="Executive abstract" meta={`${deterministicFacts} deterministic facts · ${aiStatements} AI-written statements`}>
      <ul className="space-y-2">
        {statements.map((s, i) =>
          s.origin === 'AI' ? (
            <li key={i} className="rounded border border-[color:var(--c-ai)] bg-[color-mix(in_srgb,var(--c-ai)_8%,transparent)] p-3" data-origin="AI">
              <div className="mb-1 flex items-center gap-2">
                <Badge tone="ai" icon="sparkle">
                  AI-written
                </Badge>
                <span className="text-body-sm text-muted">From the evidence below; it can be wrong.</span>
              </div>
              <MarkdownText text={s.text} />
            </li>
          ) : (
            <li key={i} className="flex gap-2 text-body-md" data-origin="DETERMINISTIC">
              <Icon name="check-circle" size={16} className="mt-0.5 shrink-0 text-muted" />
              <span>{s.text}</span>
            </li>
          ),
        )}
      </ul>
      <div className="mt-4">
        <Kpis report={report} />
      </div>
    </Card>
  )
}

function PriorityCard({ item, investigation }: { item: PriorityItem; investigation: Investigation }) {
  const base = `/repositories/${investigation.repositoryId}`
  const snapshot = `snapshot=${investigation.snapshotId}`
  return (
    <li className="min-w-0 rounded-lg border border-line bg-canvas p-4">
      <div className="flex flex-wrap items-center gap-2">
        <span className="font-mono text-headline-md">#{item.rank}</span>
        <SeverityBadge severity={item.severity} />
        <Badge tone="neutral">{item.area}</Badge>
        <span className="ml-auto font-mono text-body-sm" title="Sum of the visible factors; a triage aid, not a probability">
          score {item.score}/{item.maxScore}
        </span>
      </div>
      <h3 className="mt-2 text-body-lg font-semibold">{item.title}</h3>
      {item.description && <p className="mt-1 text-body-md text-fg-2 [overflow-wrap:anywhere]">{item.description}</p>}
      <dl className="mt-3 grid gap-2 sm:grid-cols-2">
        <div className="min-w-0">
          <dt className="font-mono text-label-sm uppercase tracking-wider text-muted">Evidence anchor</dt>
          <dd className="text-body-md [overflow-wrap:anywhere]">
            {item.evidence.filePath ? (
              item.evidence.sourceUrl ? (
                <a className="font-mono text-primary underline" href={item.evidence.sourceUrl} target="_blank" rel="noreferrer noopener">
                  {item.evidence.filePath}
                  {item.evidence.line ? `:${item.evidence.line}` : ''}
                </a>
              ) : (
                <span className="font-mono">{item.evidence.filePath}</span>
              )
            ) : (
              'repository-wide'
            )}{' '}
            <span className="text-muted">
              · {item.evidence.occurrences} occurrence{item.evidence.occurrences === 1 ? '' : 's'} · {item.evidence.ruleId ?? 'no rule id'} · {item.evidence.confidence}
            </span>
          </dd>
        </div>
        <div className="min-w-0">
          <dt className="font-mono text-label-sm uppercase tracking-wider text-muted">Required remedy</dt>
          <dd className="text-body-md [overflow-wrap:anywhere]">{item.remedy}</dd>
        </div>
      </dl>
      <Accordion title={<span className="text-body-sm">How the score was built</span>}>
        <table className="w-full text-left text-body-sm">
          <thead>
            <tr className="font-mono text-label-sm uppercase text-muted">
              <th className="py-1 font-normal">Factor</th>
              <th className="py-1 font-normal">Value</th>
              <th className="py-1 text-right font-normal">Points</th>
            </tr>
          </thead>
          <tbody>
            {item.criteria.map((c) => (
              <tr key={c.id} className="border-t border-line" title={c.explanation}>
                <td className="py-1">{c.label}</td>
                <td className="py-1 text-fg-2">{c.value}</td>
                <td className="py-1 text-right font-mono">
                  {c.points}/{c.maxPoints}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </Accordion>
      {item.aiNote && (
        <p className="mt-2 rounded border border-[color:var(--c-ai)] bg-[color-mix(in_srgb,var(--c-ai)_8%,transparent)] p-2 text-body-sm" data-origin="AI">
          <Badge tone="ai" icon="sparkle">
            AI-written
          </Badge>{' '}
          {item.aiNote}
        </p>
      )}
      <div className="mt-3 flex flex-wrap gap-2">
        {item.links.map((link, i) => {
          if (link.kind === 'finding' && link.findingId)
            return (
              <Link key={i} className="rounded border border-line-strong px-2 py-1 text-body-sm hover:bg-raised" to={`${base}?tab=${tabFor(item.area)}&${snapshot}&finding=${link.findingId}`}>
                Open evidence: finding
              </Link>
            )
          if (link.kind === 'impact' && link.filePath)
            return (
              <Link key={i} className="rounded border border-line-strong px-2 py-1 text-body-sm hover:bg-raised" to={`${base}/impact?${snapshot}&symbol=${encodeURIComponent(simpleName(link.filePath))}`}>
                Open evidence: impact analysis
              </Link>
            )
          if (link.kind === 'search' && link.query)
            return (
              <Link key={i} className="rounded border border-line-strong px-2 py-1 text-body-sm hover:bg-raised" to={`${base}/search?${snapshot}&q=${encodeURIComponent(link.query)}&type=symbol`}>
                Open evidence: search
              </Link>
            )
          return null
        })}
      </div>
    </li>
  )
}

const simpleName = (path: string): string => path.slice(path.lastIndexOf('/') + 1).replace(/\..*$/, '')
const tabFor = (area: string): string => (/security/i.test(area) ? 'security' : /architecture/i.test(area) ? 'architecture' : /test/i.test(area) ? 'tests' : 'code-quality')

function Priorities({ report, investigation }: { report: InvestigationReport; investigation: Investigation }) {
  const [shown, setShown] = useState(PAGE)
  return (
    <Card icon="sort" title="Priority ranking model" meta={`${report.priorities.length} ranked risks`}>
      <p className="text-body-sm text-fg-2">{report.priorityModel.formula}</p>
      <ul className="mt-2 flex flex-wrap gap-2" aria-label="Scoring factors">
        {report.priorityModel.factors.map((f) => (
          <li key={f.id} title={f.description}>
            <Badge tone="neutral">
              {f.label} ≤ {f.maxPoints}
            </Badge>
          </li>
        ))}
      </ul>
      {report.priorities.length === 0 ? (
        <p className="mt-3 text-body-md text-muted">No risk could be ranked: the analyzed categories reported no findings with a severity. Categories that were not analyzed are listed under the specialists.</p>
      ) : (
        <ul className="mt-3 space-y-3">
          {report.priorities.slice(0, shown).map((item) => (
            <PriorityCard key={item.rank} item={item} investigation={investigation} />
          ))}
        </ul>
      )}
      {shown < report.priorities.length && (
        <div className="mt-3">
          <Button onClick={() => setShown((n) => n + PAGE)}>Show more risks ({report.priorities.length - shown} left)</Button>
        </div>
      )}
    </Card>
  )
}

function Provenance({ report }: { report: InvestigationReport }) {
  return (
    <Card icon="shield" title="Epistemic provenance" meta="what is proven and what is inferred">
      <div className="grid gap-4 lg:grid-cols-2">
        <section aria-label="Deterministic fact extract" className="min-w-0">
          <h3 className="font-mono text-label-sm uppercase tracking-wider text-muted">Deterministic fact extract</h3>
          <ul className="mt-2 space-y-2">
            {report.provenance.deterministic.length === 0 && <li className="text-body-sm text-muted">No finding evidence to extract.</li>}
            {report.provenance.deterministic.map((f, i) => (
              <li key={i} className="rounded border border-line bg-canvas p-2">
                <p className="font-mono text-body-sm [overflow-wrap:anywhere]">{f.excerpt}</p>
                <p className="mt-1 text-body-sm text-muted [overflow-wrap:anywhere]">
                  {f.sourceUrl ? (
                    <a className="text-primary underline" href={f.sourceUrl} target="_blank" rel="noreferrer noopener">
                      {f.reference}
                    </a>
                  ) : (
                    f.reference
                  )}
                </p>
              </li>
            ))}
          </ul>
        </section>
        <section aria-label="AI contextual reasoning" className="min-w-0">
          <h3 className="font-mono text-label-sm uppercase tracking-wider text-ai-text">AI contextual reasoning</h3>
          <ul className="mt-2 space-y-2">
            {report.provenance.aiReasoning.length === 0 && <li className="text-body-sm text-muted">No AI reasoning in this report ({report.ai.reason ?? report.ai.status}).</li>}
            {report.provenance.aiReasoning.map((r, i) => (
              <li key={i} className="rounded border border-[color:var(--c-ai)] bg-[color-mix(in_srgb,var(--c-ai)_8%,transparent)] p-2" data-origin="AI">
                <p className="flex flex-wrap items-center gap-2 text-body-sm">
                  <Badge tone="ai" icon="sparkle">
                    {r.role}
                  </Badge>
                  <span className="font-mono text-muted">
                    {r.model ?? 'model unknown'}
                    {r.latencyMs != null ? ` · ${formatDuration(r.latencyMs)}` : ''}
                    {r.fromCache ? ' · cached' : ''}
                  </span>
                </p>
                <MarkdownText text={r.text} />
              </li>
            ))}
          </ul>
        </section>
      </div>
    </Card>
  )
}

function Specialist({ section, open }: { section: SpecialistSection; open: boolean }) {
  return (
    <Accordion
      key={`${section.role}-${open}`}
      defaultOpen={open}
      title={
        <span className="flex flex-wrap items-center gap-2">
          <span className="font-mono text-muted">{String(section.number).padStart(2, '0')}</span>
          <span className="text-body-md">{section.title}</span>
          <SpecialistChip status={section.status} issueCount={section.issueCount} />
        </span>
      }
      right={<span className="hidden max-w-md truncate text-body-sm text-muted md:inline">{section.summary}</span>}
    >
      <div className="space-y-3">
        {section.summary && <p className="text-body-md">{section.summary}</p>}
        {section.items.length > 0 && (
          <ul className="space-y-1">
            {section.items.slice(0, 15).map((item, i) => (
              <li key={i} className="flex flex-wrap items-start gap-2 text-body-sm">
                {item.severity && <SeverityBadge severity={item.severity} />}
                <span className="min-w-0 break-words">{item.title}</span>
                {item.filePath && (
                  <span className="font-mono text-muted">
                    {item.filePath}
                    {item.line ? `:${item.line}` : ''}
                  </span>
                )}
              </li>
            ))}
            {section.items.length > 15 && <li className="text-body-sm text-muted">and {section.items.length - 15} more in the audit trail.</li>}
          </ul>
        )}
        {section.ai && (
          <div className="rounded border border-[color:var(--c-ai)] bg-[color-mix(in_srgb,var(--c-ai)_8%,transparent)] p-2" data-origin="AI">
            <Badge tone="ai" icon="sparkle">
              AI-written assessment
            </Badge>
            <MarkdownText text={section.ai.text} />
            {section.ai.concerns.map((c, i) => (
              <p key={i} className="text-body-sm">
                <strong>{c.title}.</strong> {c.explanation}
              </p>
            ))}
          </div>
        )}
        {section.additionalEvidence.length > 0 && (
          <ul className="space-y-1 text-body-sm">
            {section.additionalEvidence.map((a, i) => (
              <li key={i}>
                <Badge tone={a.status === 'SUCCESS' ? 'success' : 'warning'} icon={a.status === 'SUCCESS' ? 'check-circle' : 'warning'}>
                  Follow-up {a.status.toLowerCase()}
                </Badge>{' '}
                <code className="font-mono">{a.tool}</code> {a.target}: {a.summary}
              </li>
            ))}
          </ul>
        )}
        {section.limitations.length > 0 && (
          <ul className="list-disc pl-5 text-body-sm text-muted">
            {section.limitations.map((l, i) => (
              <li key={i}>{l}</li>
            ))}
          </ul>
        )}
        <p className="text-body-sm text-muted">
          Tools used:{' '}
          {section.tools.length === 0
            ? 'none'
            : section.tools.map((t) => (
                <code key={t} className="mr-1 rounded bg-raised px-1.5 font-mono">
                  {t}
                </code>
              ))}
        </p>
      </div>
    </Accordion>
  )
}

function Specialists({ report }: { report: InvestigationReport }) {
  const [open, setOpen] = useState(false)
  return (
    <Card
      icon="dashboard"
      title="Specialist analysis matrix"
      actions={
        <span className="flex gap-2">
          <Button onClick={() => setOpen(true)}>Expand all</Button>
          <Button onClick={() => setOpen(false)}>Collapse all</Button>
        </span>
      }
    >
      <div className="space-y-2">
        {report.specialists.map((s) => (
          <Specialist key={s.role} section={s} open={open} />
        ))}
      </div>
    </Card>
  )
}

/** The final report (Step 7.13 C). Deterministic facts and AI statements are visibly different. */
export default function InvestigationReportView({ investigation }: { investigation: Investigation }) {
  const report = investigation.report
  if (!report) return null
  const partial = report.status === 'PARTIAL'
  return (
    <div className="space-y-4">
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <h1 className="text-headline-lg font-semibold tracking-tight">{report.title}</h1>
          <p className="mt-1 flex flex-wrap items-center gap-2 text-body-sm text-fg-2">
            <Badge tone={partial ? 'warning' : 'success'} icon={partial ? 'warning' : 'check-circle'}>
              {partial ? 'Partial' : 'FINAL'}
            </Badge>
            <span>{formatDuration(investigation.durationMs) ?? 'duration n/a'}</span>
            <span>·</span>
            <span>
              {investigation.usage.aiCalls}/{investigation.budgets.maxAiCalls} AI calls
            </span>
            <span>·</span>
            <span>{report.specialists.length} specialists</span>
            <span>·</span>
            <span className="inline-flex items-center gap-1">
              <Icon name="lock" size={12} /> Read-only
            </span>
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <Button icon="download" onClick={() => exportReport(investigation, 'json')}>
            Export JSON
          </Button>
          <Button icon="download" onClick={() => exportReport(investigation, 'md')}>
            Export Markdown
          </Button>
          <Link className="inline-flex h-8 items-center rounded border border-line-strong px-3 text-body-md hover:bg-raised" to={`/repositories/${investigation.repositoryId}/investigations?snapshot=${investigation.snapshotId}`}>
            Run again
          </Link>
        </div>
      </header>
      {partial && <Notice tone="warning">{report.partialReason ?? 'Stopped early.'} The findings below are what was gathered before that; sections that did not run are marked Skipped.</Notice>}
      <Abstract report={report} />
      <Priorities report={report} investigation={investigation} />
      <Provenance report={report} />
      <Specialists report={report} />
      <div className="grid gap-4 lg:grid-cols-2">
        <Card icon="info" title="Uncertainty & static boundaries">
          <ul className="list-disc space-y-1 pl-5 text-body-md">
            {report.uncertainties.map((u, i) => (
              <li key={i}>{u}</li>
            ))}
          </ul>
        </Card>
        <Card icon="play" title="Suggested verification next steps" meta="shown, never executed">
          <ul className="space-y-3">
            {report.nextSteps.map((n, i) => (
              <li key={i}>
                <p className="text-body-md">{n.title}</p>
                {n.command && (
                  <p className="mt-1 flex items-center gap-2">
                    <code className="min-w-0 break-all rounded bg-raised px-2 py-1 font-mono text-code-md">{n.command}</code>
                    <CopyButton value={n.command} label="Copy command" labelOnly compact />
                  </p>
                )}
                <p className="text-body-sm text-muted">{n.note}</p>
              </li>
            ))}
          </ul>
        </Card>
      </div>
      <p className="text-body-sm">
        <Link className="text-primary underline" to={`/investigations/${investigation.id}/audit`}>
          Open the audit trail ({investigation.usage.steps} steps)
        </Link>
      </p>
    </div>
  )
}
