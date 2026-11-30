import { useEffect, useState } from 'react'
import { Badge, Button, Card, Icon, ProgressBar } from '../ui'
import { Notice } from '../ui/Layout'
import { useCancelInvestigation } from '../../hooks/investigations'
import { formatDuration } from '../../lib/format'
import type { Investigation } from '../../types/api'
import { InvestigationStatusBadge, formatTokens } from './common'

const STEP_STATUS: Record<string, { label: string; icon: string; tone: 'neutral' | 'running' | 'success' | 'failed' }> = {
  QUEUED: { label: 'Queued', icon: 'hourglass', tone: 'neutral' },
  RUNNING: { label: 'Running', icon: 'spinner', tone: 'running' },
  COMPLETED: { label: 'Completed', icon: 'check-circle', tone: 'success' },
  SKIPPED: { label: 'Skipped', icon: 'skip', tone: 'neutral' },
  FAILED: { label: 'Failed', icon: 'error', tone: 'failed' },
}

function Meter({ label, used, cap, unit, estimated }: { label: string; used: number; cap: number; unit?: string; estimated?: boolean }) {
  return (
    <div>
      <div className="flex items-baseline justify-between gap-2 text-body-sm">
        <span className="font-mono text-label-sm uppercase tracking-wider text-muted">{label}</span>
        <span className="font-mono">
          {unit === 'tokens' ? formatTokens(used, estimated) : used} / {unit === 'tokens' ? formatTokens(cap) : cap}
        </span>
      </div>
      <ProgressBar value={Math.min(used, cap)} max={Math.max(cap, 1)} label={`${label}: ${used} of ${cap}`} tone="ai" />
    </div>
  )
}

/** Milliseconds since `startedAt`, ticking once a second (the clock is read in an effect, not during render). */
function useElapsed(startedAt: string | null): number {
  const [elapsed, setElapsed] = useState(0)
  useEffect(() => {
    if (!startedAt) return
    const tick = () => setElapsed(Math.max(0, Date.now() - new Date(startedAt).getTime()))
    tick()
    const timer = setInterval(tick, 1000)
    return () => clearInterval(timer)
  }, [startedAt])
  return elapsed
}

/** Live view of a running (or queued) investigation: budgets, steps by specialist, Cancel. No Stitch design: built from the design-system parts. */
export default function InvestigationProgress({ investigation }: { investigation: Investigation }) {
  const cancel = useCancelInvestigation(investigation.id)
  const [confirming, setConfirming] = useState(false)
  const elapsed = useElapsed(investigation.startedAt)
  const cancelling = investigation.cancelRequested || cancel.isPending

  return (
    <div className="space-y-4">
      <Card
        icon="investigation"
        title={investigation.typeTitle}
        meta={<InvestigationStatusBadge status={investigation.status} />}
        actions={
          confirming ? (
            <span className="flex items-center gap-2 text-body-sm">
              Stop this investigation? It keeps a partial report.
              <Button variant="danger" busy={cancel.isPending} onClick={() => cancel.mutate(undefined, { onSettled: () => setConfirming(false) })}>
                Yes, cancel
              </Button>
              <Button onClick={() => setConfirming(false)}>Keep running</Button>
            </span>
          ) : (
            <Button icon="close" disabled={cancelling} onClick={() => setConfirming(true)}>
              {cancelling ? 'Cancelling...' : 'Cancel'}
            </Button>
          )
        }
      >
        <div className="grid gap-4 sm:grid-cols-3" aria-live="polite">
          <Meter label="AI calls" used={investigation.usage.aiCalls} cap={investigation.budgets.maxAiCalls} />
          <Meter label="Tokens" used={investigation.usage.tokensUsed} cap={investigation.budgets.maxTokens} unit="tokens" estimated={investigation.usage.tokensEstimated} />
          <Meter label="Tool invocations" used={investigation.usage.toolInvocations} cap={investigation.budgets.maxToolInvocations} />
        </div>
        <p className="mt-3 text-body-sm text-muted">
          Elapsed {formatDuration(elapsed) ?? '0 s'} of {formatDuration(investigation.budgets.maxDurationMs)} · {investigation.usage.steps} steps recorded · read-only
        </p>
      </Card>

      {investigation.status === 'QUEUED' && <Notice>Queued: waiting for a free investigation slot.</Notice>}

      <Card icon="dashboard" title="Steps by specialist">
        <ol className="space-y-2">
          {investigation.progress.map((row) => {
            const status = STEP_STATUS[row.status] ?? STEP_STATUS.QUEUED
            return (
              <li key={row.role} className="flex flex-wrap items-center gap-3 rounded border border-line bg-canvas px-3 py-2">
                <Icon name="investigation" size={16} className="text-muted" />
                <span className="min-w-40 text-body-md">
                  {String(row.number).padStart(2, '0')} {row.title}
                </span>
                <Badge tone={status.tone} icon={status.icon}>
                  {status.label}
                </Badge>
                <span className="text-body-sm text-muted">{row.steps > 0 ? `${row.steps} steps · ${formatDuration(row.durationMs) ?? '0 s'}` : ''}</span>
                <span className="flex flex-wrap gap-1">
                  {row.tools.map((tool) => (
                    <code key={tool} className="rounded bg-raised px-1.5 font-mono text-label-sm">
                      {tool}
                    </code>
                  ))}
                </span>
                {row.tokens > 0 && <span className="ml-auto font-mono text-body-sm text-muted">{formatTokens(row.tokens)} tokens</span>}
              </li>
            )
          })}
        </ol>
      </Card>
    </div>
  )
}
