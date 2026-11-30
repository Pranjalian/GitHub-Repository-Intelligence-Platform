import { Link, useNavigate } from 'react-router'
import { Badge, Button, Card, EmptyState, ErrorState, Icon } from '../ui'
import { Notice, SkeletonRows } from '../ui/Layout'
import { useAIProviders } from '../../hooks/queries'
import { useInvestigations, useInvestigationTypes, useStartInvestigation } from '../../hooks/investigations'
import { formatDuration, formatDateTime, relativeTime } from '../../lib/format'
import type { InvestigationSummary, InvestigationType } from '../../types/api'
import { InvestigationStatusBadge, formatCost, formatTokens } from './common'

const LABEL: Record<string, string> = {
  REPOSITORY: 'Repo Structure',
  ARCHITECTURE: 'Arch & Layering',
  CODE_QUALITY: 'Quality & Smells',
  SECURITY: 'Sec & Vulnerability',
  PERFORMANCE: 'Perf & Query Paths',
  IMPACT: 'Impact & Regression',
  TEST: 'Test & Verification',
  DOCUMENTATION: 'Docs & Spec',
}

const TYPE_TITLES: Record<string, string> = { TOP_RISKS: 'Top Risks Investigation', FULL_REVIEW: 'Full Review Investigation' }

function minutes(seconds: number): string {
  return seconds >= 120 ? `${Math.round(seconds / 60)} min` : `${seconds} s`
}

function TypeCard({ type, onStart, busy, aiAvailable, error }: { type: InvestigationType; onStart: () => void; busy: boolean; aiAvailable: boolean; error: string | null }) {
  const b = type.budget
  return (
    <Card tier={1} as="article" className="flex flex-col">
      <div className="flex items-center justify-between gap-2 pt-3">
        <span className="font-mono text-label-sm uppercase tracking-wider text-muted">{type.tag} profile</span>
        <span className="flex gap-1">
          {type.recommended && <Badge tone="primary">Recommended</Badge>}
          <Badge tone="neutral">Time limit {minutes(b.maxDurationSeconds)}</Badge>
        </span>
      </div>
      <h2 className="mt-2 text-headline-md font-semibold tracking-tight">{type.title}</h2>
      <p className="mt-1 text-body-md text-fg-2">{type.description}</p>
      <dl className="mt-3 grid grid-cols-2 gap-3 rounded border border-line bg-canvas p-3" aria-label={`Configured budget of ${type.title}`}>
        <div>
          <dt className="font-mono text-label-sm uppercase tracking-wider text-muted">AI call cap</dt>
          <dd className="text-body-md">{b.maxAiCalls}</dd>
        </div>
        <div>
          <dt className="font-mono text-label-sm uppercase tracking-wider text-muted">Token cap</dt>
          <dd className="text-body-md">{b.maxTokens.toLocaleString('en-US')}</dd>
        </div>
        <div>
          <dt className="font-mono text-label-sm uppercase tracking-wider text-muted">Tool invocation cap</dt>
          <dd className="text-body-md">{b.maxToolInvocations}</dd>
        </div>
        <div>
          <dt className="font-mono text-label-sm uppercase tracking-wider text-muted">Time limit</dt>
          <dd className="text-body-md">{minutes(b.maxDurationSeconds)}</dd>
        </div>
      </dl>
      <p className="mt-3 font-mono text-label-sm uppercase tracking-wider text-muted">Scope covered</p>
      <ul className="mt-1 flex flex-wrap gap-1.5">
        {type.scope.map((s) => (
          <li key={s}>
            <Badge tone="neutral">{s}</Badge>
          </li>
        ))}
      </ul>
      {!aiAvailable && (
        <p className="mt-3 text-body-sm text-muted">AI synthesis unavailable: deterministic summary only. The investigation still runs and every finding stays evidence-backed.</p>
      )}
      {error && (
        <p role="alert" className="mt-2 text-body-sm text-[color:var(--t-failed)]">
          {error}
        </p>
      )}
      <div className="mt-auto pt-4">
        <Button variant={type.recommended ? 'primary' : 'secondary'} icon="play" busy={busy} onClick={onStart} className="w-full justify-center">
          Start {type.title}
        </Button>
      </div>
    </Card>
  )
}

function LedgerRow({ item }: { item: InvestigationSummary }) {
  const duration = formatDuration(item.durationMs)
  const partial = item.partial || item.status === 'BUDGET_REACHED' || item.status === 'CANCELLED'
  const active = item.status === 'QUEUED' || item.status === 'RUNNING'
  return (
    <tr className="border-t border-line align-top">
      <td className="px-3 py-3">
        <span className="text-body-md">{TYPE_TITLES[item.type] ?? item.type}</span>
      </td>
      <td className="px-3 py-3 text-body-sm text-fg-2" title={formatDateTime(item.requestedAt)}>
        {relativeTime(item.requestedAt)}
      </td>
      <td className="px-3 py-3 text-body-sm">{item.specialistCount} specialists</td>
      <td className="px-3 py-3">
        <InvestigationStatusBadge status={item.status} />
        {item.status === 'BUDGET_REACHED' && item.budgetReason && <p className="mt-1 max-w-56 text-body-sm text-muted">{item.budgetReason} Partial findings saved.</p>}
        {item.status === 'FAILED' && item.failureReason && <p className="mt-1 max-w-56 text-body-sm text-muted">{item.failureReason}</p>}
      </td>
      <td className="px-3 py-3 font-mono text-body-sm">
        {item.aiCalls}/{item.maxAiCalls} calls · {formatTokens(item.tokensUsed, item.tokensEstimated)} tokens · {formatCost(item.estimatedCost, item.currency)}
      </td>
      <td className="px-3 py-3 text-body-sm">{duration ?? (active ? 'running' : 'n/a')}</td>
      <td className="px-3 py-3">
        <div className="flex flex-wrap justify-end gap-2">
          {item.status !== 'FAILED' && (
            <Link className="rounded border border-line-strong px-2 py-1 text-body-sm hover:bg-raised" to={`/investigations/${item.id}`}>
              {active ? 'Open progress' : partial ? 'Partial report' : 'View report'}
            </Link>
          )}
          <Link className="rounded px-2 py-1 text-body-sm text-fg-2 hover:bg-raised" to={`/investigations/${item.id}/audit`}>
            Audit trail
          </Link>
        </div>
      </td>
    </tr>
  )
}

/** Start cards, the specialist pool and the audit ledger of one commit (Step 7.13 A). */
export default function InvestigationStart({ repositoryId, snapshotId, commitSha }: { repositoryId: string; snapshotId: string; commitSha: string }) {
  const navigate = useNavigate()
  const types = useInvestigationTypes()
  const history = useInvestigations(repositoryId, snapshotId)
  const providers = useAIProviders()
  const start = useStartInvestigation(repositoryId, snapshotId)
  const aiAvailable = providers.data?.available === true
  const defaultProvider = providers.data?.providers.find((p) => p.id === providers.data?.defaultProvider)

  function begin(id: InvestigationType['id']) {
    start.mutate({ type: id }, { onSuccess: (run) => navigate(`/investigations/${run.id}`) })
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="max-w-3xl text-body-md text-fg-2">Run deterministic multi-specialist deep dives over this commit's stored analysis, then a bounded AI synthesis. Every step is recorded in an audit trail.</p>
        <span className="flex flex-wrap items-center gap-2">
          <Badge tone={aiAvailable ? 'ai' : 'neutral'} icon={aiAvailable ? 'sparkle' : 'info'}>
            {aiAvailable ? `AI: ${defaultProvider?.id ?? providers.data?.defaultProvider ?? 'configured'}` : 'AI unavailable'}
          </Badge>
          <Badge tone="ai" icon="sparkle">
            Bounded synthesis
          </Badge>
        </span>
      </div>

      {types.isPending ? (
        <SkeletonRows rows={3} label="Loading investigation types" />
      ) : types.error ? (
        <ErrorState title="Could not load the investigation types" message={types.error.message} />
      ) : (
        <div className="grid gap-4 lg:grid-cols-2">
          {types.data.map((type) => (
            <TypeCard
              key={type.id}
              type={type}
              aiAvailable={aiAvailable}
              busy={start.isPending && start.variables?.type === type.id}
              error={start.isError && start.variables?.type === type.id ? start.error.message : null}
              onStart={() => begin(type.id)}
            />
          ))}
        </div>
      )}

      <Card icon="dashboard" title="Specialist pool" meta="eight roles, one tool allowlist each">
        <ul className="grid gap-2 sm:grid-cols-2 lg:grid-cols-4">
          {Object.entries(LABEL).map(([role, text]) => (
            <li key={role} className="flex items-center gap-2 rounded border border-line bg-canvas px-3 py-2 text-body-md">
              <Icon name="investigation" size={14} className="text-muted" />
              {text}
            </li>
          ))}
        </ul>
        <p className="mt-3 flex items-center gap-2 text-body-sm text-muted">
          <Icon name="lock" size={14} /> All specialists use read-only tools. They cannot change files, git history or the environment.
        </p>
      </Card>

      <Card icon="commit" title="Commit audit ledger" meta={<span className="font-mono">commit {commitSha.slice(0, 7)}</span>}>
        {history.isPending ? (
          <SkeletonRows rows={2} label="Loading investigations" />
        ) : history.error ? (
          <ErrorState title="Could not load the investigations" message={history.error.message} />
        ) : history.data.length === 0 ? (
          <EmptyState title="No investigations for this commit yet" description="Start one above. Each run is stored with its report and its audit trail." />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[56rem] text-left">
              <thead>
                <tr className="font-mono text-label-sm uppercase tracking-wider text-muted">
                  <th className="px-3 py-2 font-normal">Investigation type</th>
                  <th className="px-3 py-2 font-normal">Initiated</th>
                  <th className="px-3 py-2 font-normal">Specialists</th>
                  <th className="px-3 py-2 font-normal">Status</th>
                  <th className="px-3 py-2 font-normal">Resource ledger (calls / tokens / cost)</th>
                  <th className="px-3 py-2 font-normal">Duration</th>
                  <th className="px-3 py-2 text-right font-normal">Actions</th>
                </tr>
              </thead>
              <tbody>
                {history.data.map((item) => (
                  <LedgerRow key={item.id} item={item} />
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
      {!aiAvailable && <Notice>AI is off or unavailable, so reports are a deterministic prioritised summary. Configure a provider under AI Settings to add the bounded synthesis.</Notice>}
    </div>
  )
}
