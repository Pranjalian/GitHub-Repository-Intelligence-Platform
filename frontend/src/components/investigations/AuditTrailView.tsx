import { useState } from 'react'
import { Link } from 'react-router'
import { Badge, Card, CopyButton, ErrorState, FilterChip, Icon, Input, Pagination, StatCard } from '../ui'
import { Notice, SkeletonRows } from '../ui/Layout'
import { auditExportUrl } from '../../api/investigations'
import { useAuditPage } from '../../hooks/investigations'
import { formatDuration } from '../../lib/format'
import type { AuditStep, Investigation } from '../../types/api'
import { formatTokens } from './common'

const ROLE_CHIPS: [string, string][] = [
  ['REPOSITORY', 'Repo'],
  ['ARCHITECTURE', 'Arch'],
  ['CODE_QUALITY', 'Quality'],
  ['SECURITY', 'Security'],
  ['PERFORMANCE', 'Perf'],
  ['IMPACT', 'Impact'],
  ['TEST', 'Test'],
  ['DOCUMENTATION', 'Docs'],
  ['ORCHESTRATOR', 'Orchestrator'],
]

const PAGE_SIZE = 10

const pretty = (value: unknown): string => {
  try {
    return JSON.stringify(value, null, 2)
  } catch {
    return String(value)
  }
}

function StepStatus({ step }: { step: AuditStep }) {
  const warn = step.warnings.length
  if (step.status === 'SUCCESS') return <Badge tone="success" icon="check-circle">SUCCESS</Badge>
  if (step.status === 'WARN') return <Badge tone="warning" icon="warning">WARN ({warn})</Badge>
  if (step.status === 'FAILED') return <Badge tone="failed" icon="error">FAILED</Badge>
  if (step.status === 'REJECTED') return <Badge tone="high" icon="error">REJECTED</Badge>
  return <Badge tone="neutral" icon="skip">SKIPPED</Badge>
}

function StepRow({ step }: { step: AuditStep }) {
  const ai = step.engine === 'AI'
  return (
    <li className="rounded-lg border border-line bg-canvas p-3" data-testid={`step-${step.ordinal}`}>
      <div className="flex flex-wrap items-center gap-2">
        <span className="font-mono text-body-sm text-muted">#{String(step.ordinal).padStart(3, '0')}</span>
        <span className="font-mono text-body-sm text-muted">+{formatDuration(step.offsetMs) ?? '0 ms'}</span>
        <Badge tone="neutral">{step.roleTitle}</Badge>
        <code className="font-mono text-body-md">{step.toolId}</code>
        {ai ? (
          <Badge tone="ai" icon="sparkle">AI specialist</Badge>
        ) : (
          <Badge tone="neutral" icon="lock">DETERMINISTIC</Badge>
        )}
        <StepStatus step={step} />
        <span className="ml-auto font-mono text-body-sm text-muted">{formatDuration(step.durationMs) ?? '0 ms'}</span>
      </div>
      <div className="mt-2 grid gap-3 lg:grid-cols-2">
        <section aria-label={`Invocation inputs of step ${step.ordinal}`} className="min-w-0">
          <div className="flex items-center justify-between">
            <h3 className="font-mono text-label-sm uppercase tracking-wider text-muted">Invocation inputs</h3>
            <CopyButton value={pretty(step.inputs)} label="Copy inputs" labelOnly compact />
          </div>
          <pre className="mt-1 max-h-48 overflow-auto whitespace-pre-wrap [overflow-wrap:anywhere] rounded bg-raised p-2 font-mono text-code-md">{pretty(step.inputs)}</pre>
        </section>
        <section aria-label={`Resolved evidence of step ${step.ordinal}`} className="min-w-0">
          <h3 className="font-mono text-label-sm uppercase tracking-wider text-muted">Resolved evidence / inferred output</h3>
          <p className="mt-1 whitespace-pre-wrap [overflow-wrap:anywhere] text-body-md">{step.outputText ?? 'No text output.'}</p>
          {step.evidence.length > 0 && (
            <ul className="mt-1 flex flex-wrap gap-1.5">
              {step.evidence.slice(0, 8).map((e, i) => (
                <li key={i} className="font-mono text-label-sm">
                  {e.filePath ? (
                    e.sourceUrl ? (
                      <a className="text-primary underline" href={e.sourceUrl} target="_blank" rel="noreferrer noopener">
                        {e.filePath.slice(e.filePath.lastIndexOf('/') + 1)}
                        {e.startLine ? `:${e.startLine}` : ''}
                      </a>
                    ) : (
                      <span>
                        {e.filePath.slice(e.filePath.lastIndexOf('/') + 1)}
                        {e.startLine ? `:${e.startLine}` : ''}
                      </span>
                    )
                  ) : (
                    <span className="text-muted">{e.id ?? e.kind}: {e.label ?? e.kind}</span>
                  )}
                </li>
              ))}
            </ul>
          )}
          {step.warnings.length > 0 && (
            <ul className="mt-1 list-disc pl-4 text-body-sm text-muted">
              {step.warnings.map((w, i) => (
                <li key={i}>{w}</li>
              ))}
            </ul>
          )}
          {ai && step.ai && (
            <dl className="mt-2 grid grid-cols-2 gap-x-3 gap-y-1 rounded border border-[color:var(--c-ai)] p-2 text-body-sm" aria-label="AI call details">
              <dt className="text-muted">Model</dt>
              <dd className="font-mono">{step.ai.model ?? 'unknown'}</dd>
              <dt className="text-muted">Temperature</dt>
              <dd className="font-mono">{step.ai.temperature ?? 'n/a'}</dd>
              <dt className="text-muted">Prompt hash</dt>
              <dd className="font-mono break-all">{step.ai.promptHash?.slice(0, 16) ?? 'n/a'}</dd>
              <dt className="text-muted">Evidence tokens</dt>
              <dd className="font-mono">{step.ai.evidenceTokensEstimated ?? 'n/a'} (est.)</dd>
              <dt className="text-muted">Tokens in / out</dt>
              <dd className="font-mono">
                {step.inputTokens ?? 'n/a'} / {step.outputTokens ?? 'n/a'}
                {step.tokensEstimated ? ' (est.)' : ''}
              </dd>
              <dt className="text-muted">Cache</dt>
              <dd className="font-mono">{step.ai.cache ?? 'n/a'}</dd>
            </dl>
          )}
        </section>
      </div>
      <p className="mt-2 break-all font-mono text-label-sm text-muted" title="SHA-256 over this step and the previous step's hash">
        hash {step.recordHash.slice(0, 16)}… ← {step.prevHash.slice(0, 8)}…
      </p>
    </li>
  )
}

/** The audit trail (Step 7.13 D). Everything shown is the stored, secret-redacted version. */
export default function AuditTrailView({ investigation }: { investigation: Investigation }) {
  const [role, setRole] = useState('')
  const [engine, setEngine] = useState('')
  const [text, setText] = useState('')
  const [page, setPage] = useState(0)
  const audit = useAuditPage(investigation.id, { role, engine, q: text, page, size: PAGE_SIZE })
  const verified = investigation.chainVerified === true
  const data = audit.data

  return (
    <div className="space-y-4">
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <h1 className="text-headline-lg font-semibold tracking-tight">Investigation Audit Trail</h1>
          <p className="mt-1 text-body-sm text-fg-2">
            {investigation.typeTitle} · <span className="font-mono">record {investigation.id.slice(0, 8)}</span> ·{' '}
            <Link className="text-primary underline" to={`/investigations/${investigation.id}`}>
              Back to the report
            </Link>
          </p>
          <p className="mt-1 flex flex-wrap items-center gap-2 text-body-sm">
            {verified ? (
              <>
                <Badge tone="success" icon="check-circle">Sealed record</Badge>
                <span className="font-mono break-all">{investigation.ledgerHash}</span>
                {investigation.ledgerHash && <CopyButton value={investigation.ledgerHash} label="Copy raw SHA-256" />}
              </>
            ) : investigation.chainVerified === false ? (
              <Badge tone="failed" icon="error">Hash chain does not verify: the stored trail was changed</Badge>
            ) : (
              <Badge tone="neutral" icon="info">Recorded</Badge>
            )}
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <a className="inline-flex h-8 items-center gap-1.5 rounded border border-line-strong px-3 text-body-md hover:bg-raised" href={auditExportUrl(investigation.id, 'json')} download>
            <Icon name="download" size={14} /> Export JSON
          </a>
          <a className="inline-flex h-8 items-center gap-1.5 rounded border border-line-strong px-3 text-body-md hover:bg-raised" href={auditExportUrl(investigation.id, 'csv')} download>
            <Icon name="download" size={14} /> Export CSV
          </a>
        </div>
      </header>

      <Notice>
        <Icon name="lock" size={14} className="mr-1 inline" /> All tools run read-only: no filesystem, git or environment writes.{' '}
        {verified && investigation.ledgerHash ? <span className="font-mono">Ledger {investigation.ledgerHash.slice(0, 16)}…</span> : null}
      </Notice>

      {data && (
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <StatCard label="Execution steps" value={String(data.totalSteps)} sub={`${investigation.usage.toolInvocations} tool calls`} />
          <StatCard label="Probabilistic tokens" value={formatTokens(data.tokens, data.tokensEstimated)} sub={`${data.aiSteps} AI steps`} />
          <StatCard label="Write invocations" value={String(data.writeInvocations)} sub="computed from the steps" />
          <StatCard label="Total elapsed" value={formatDuration(data.totalDurationMs) ?? '0 ms'} sub="sum of step durations" />
        </div>
      )}

      <Card icon="filter" title="Filter">
        <div className="flex flex-wrap items-center gap-2" role="group" aria-label="Filter by specialist">
          <FilterChip selected={role === ''} onClick={() => { setRole(''); setPage(0) }} count={data?.totalSteps}>All</FilterChip>
          {ROLE_CHIPS.filter(([id]) => (data?.roleCounts[id] ?? 0) > 0).map(([id, label]) => (
            <FilterChip key={id} selected={role === id} onClick={() => { setRole(id); setPage(0) }} count={data?.roleCounts[id]}>
              {label}
            </FilterChip>
          ))}
        </div>
        <div className="mt-3 flex flex-wrap items-end gap-3">
          <div className="min-w-60 flex-1">
            <Input icon="search" aria-label="Search step inputs" placeholder="Search tool, inputs and output" value={text} onChange={(e) => { setText(e.target.value); setPage(0) }} />
          </div>
          <div className="flex gap-2" role="group" aria-label="Tool type">
            <FilterChip selected={engine === ''} onClick={() => { setEngine(''); setPage(0) }}>Any tool</FilterChip>
            <FilterChip selected={engine === 'DETERMINISTIC'} onClick={() => { setEngine('DETERMINISTIC'); setPage(0) }}>Deterministic</FilterChip>
            <FilterChip selected={engine === 'AI'} onClick={() => { setEngine('AI'); setPage(0) }}>AI</FilterChip>
          </div>
        </div>
      </Card>

      {audit.isPending ? (
        <SkeletonRows rows={4} label="Loading the audit trail" />
      ) : audit.error ? (
        <ErrorState title="Could not load the audit trail" message={audit.error.message} />
      ) : (
        <>
          <ol className="space-y-3" aria-label="Audit steps">
            {data!.items.map((step) => (
              <StepRow key={step.id} step={step} />
            ))}
            {data!.items.length === 0 && <li className="text-body-md text-muted">No steps match the filters.</li>}
          </ol>
          <Pagination page={data!.page} totalPages={data!.totalPages} totalElements={data!.totalElements} shown={data!.items.length} pageSize={PAGE_SIZE} onPage={setPage} />
          <p className="text-body-sm text-muted">
            {verified ? `${data!.verifiedSteps} of ${data!.totalSteps} events verified` : investigation.chainVerified === false ? 'Verification failed' : 'Not sealed yet'}
          </p>
        </>
      )}
    </div>
  )
}
