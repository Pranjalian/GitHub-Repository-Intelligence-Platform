import { useEffect, useRef } from 'react'
import { useRunEvents, type LogState, type RunEvent } from '../../hooks/useRunEvents'
import { formatDuration } from '../../lib/format'
import Badge from '../ui/Badge'

const STATE_TEXT: Record<LogState, string> = {
  connecting: 'Connecting...',
  live: 'Live',
  ended: 'Finished',
  unavailable: 'Not available',
}

const LEVEL_CLASS: Record<RunEvent['level'], string> = {
  INFO: 'text-fg-2',
  WARN: 'text-[color:var(--t-warning-fg)]',
  ERROR: 'text-[color:var(--t-failed-fg)]',
}

function counts(event: RunEvent): string {
  return Object.entries(event.counts)
    .map(([name, value]) => `${value} ${name}`)
    .join(', ')
}

/**
 * The live log of one run: phases and one line per analyzer (status, duration, counts). It shows only structured
 * facts the platform recorded, scrubbed of secrets and bounded; raw output of a scanner is never shown here. It
 * works for a finished run too (the log is kept in memory for a while), and says so when there is nothing to show.
 */
export default function LiveLog({ runId, title = 'Live log' }: { runId: string; title?: string }) {
  const { events, state } = useRunEvents(runId)
  const end = useRef<HTMLDivElement>(null)

  useEffect(() => {
    end.current?.scrollIntoView?.({ block: 'nearest' })
  }, [events.length])

  if (state === 'unavailable' && events.length === 0) return null

  return (
    <section aria-label={title} className="rounded-lg border border-line bg-surface">
      <header className="flex flex-wrap items-center gap-2 border-b border-line px-3 py-2">
        <h3 className="font-mono text-label-sm uppercase tracking-wider text-muted">{title}</h3>
        <Badge tone={state === 'live' ? 'running' : 'neutral'}>{STATE_TEXT[state]}</Badge>
        <span className="text-body-sm text-muted">Secrets removed · bounded · no raw tool output</span>
      </header>
      <div role="log" aria-live="off" tabIndex={0} aria-label="Run events" className="max-h-64 overflow-auto p-3 font-mono text-body-sm">
        {events.length === 0 ? (
          <p className="text-muted">Waiting for the first event...</p>
        ) : (
          <ol className="space-y-0.5">
            {events.map((event) => (
              <li key={event.seq} className={`flex gap-2 ${LEVEL_CLASS[event.level]}`}>
                <time dateTime={event.at} className="shrink-0 text-muted">
                  {new Date(event.at).toLocaleTimeString([], { hour12: false })}
                </time>
                <span className="min-w-0 [overflow-wrap:anywhere]">
                  {event.message}
                  {event.durationMs != null && <span className="text-muted"> ({formatDuration(event.durationMs)})</span>}
                  {counts(event) && <span className="text-muted"> · {counts(event)}</span>}
                </span>
              </li>
            ))}
          </ol>
        )}
        <div ref={end} />
      </div>
    </section>
  )
}
