import { Badge } from '../ui'
import type { BadgeTone } from '../ui/Badge'
import type { InvestigationStatus, SpecialistStatus } from '../../types/api'

const STATUS: Record<InvestigationStatus, { tone: BadgeTone; icon: string; label: string }> = {
  QUEUED: { tone: 'neutral', icon: 'hourglass', label: 'Queued' },
  RUNNING: { tone: 'running', icon: 'spinner', label: 'Running' },
  COMPLETED: { tone: 'success', icon: 'check-circle', label: 'Completed' },
  BUDGET_REACHED: { tone: 'warning', icon: 'warning', label: 'Budget reached' },
  FAILED: { tone: 'failed', icon: 'error', label: 'Failed' },
  CANCELLED: { tone: 'neutral', icon: 'close', label: 'Cancelled' },
}

/** Status of a whole investigation: icon and text, never colour alone. */
export function InvestigationStatusBadge({ status, partial }: { status: InvestigationStatus; partial?: boolean }) {
  const entry = STATUS[status] ?? STATUS.FAILED
  return (
    <Badge tone={entry.tone} icon={entry.icon}>
      {entry.label}
      {partial && status !== 'BUDGET_REACHED' ? ' (partial)' : ''}
    </Badge>
  )
}

const SPECIALIST: Record<SpecialistStatus, { tone: BadgeTone; icon: string }> = {
  PASS: { tone: 'success', icon: 'check-circle' },
  ATTENTION: { tone: 'warning', icon: 'warning' },
  ISSUES: { tone: 'high', icon: 'error' },
  UNAVAILABLE: { tone: 'neutral', icon: 'info' },
  SKIPPED: { tone: 'neutral', icon: 'skip' },
}

/** PASS / ATTENTION / "N ISSUES" / UNAVAILABLE / SKIPPED, by the documented rule of the backend. */
export function SpecialistChip({ status, issueCount }: { status: SpecialistStatus; issueCount?: number }) {
  const entry = SPECIALIST[status] ?? SPECIALIST.UNAVAILABLE
  const text = status === 'ISSUES' ? `${issueCount ?? 0} ${issueCount === 1 ? 'ISSUE' : 'ISSUES'}` : status
  return (
    <Badge tone={entry.tone} icon={entry.icon}>
      {text}
    </Badge>
  )
}

export const formatTokens = (tokens: number, estimated = false): string => {
  const text = tokens >= 1000 ? `${(tokens / 1000).toFixed(1)}k` : String(tokens)
  return estimated ? `${text} (est.)` : text
}

export const formatCost = (cost: number | null, currency: string | null): string => (cost == null ? 'cost n/a' : `${cost.toFixed(4)} ${currency ?? ''}`.trim())
