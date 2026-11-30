import { useEffect, useState } from 'react'

/** One line of a run's live log (see the backend's RunEvent). Redacted and bounded server side. */
export interface RunEvent {
  seq: number
  at: string
  kind: 'RUN' | 'ANALYZER'
  level: 'INFO' | 'WARN' | 'ERROR'
  message: string
  analyzerId: string | null
  status: string | null
  durationMs: number | null
  counts: Record<string, number>
}

/** What the browser shows about the stream: connecting, live, ended (the run's finished line arrived) or unavailable. */
export type LogState = 'connecting' | 'live' | 'ended' | 'unavailable'

/** Lines kept in the page (the server keeps 300 per run). */
export const MAX_LOG_LINES = 300

/**
 * The run's live log over Server-Sent Events. The browser reconnects by itself and sends the last event id, so
 * the server replays exactly what was missed; lines are de-duplicated by sequence number as well. The stream is
 * closed when the page unmounts, when the run's finished line arrives, and when the browser gives up.
 */
export function useRunEvents(runId: string | undefined): { events: RunEvent[]; state: LogState } {
  // the stored state belongs to one run id; a different id starts from scratch without a reset inside the effect
  const [store, setStore] = useState<{ runId?: string; events: RunEvent[]; state: LogState }>({ events: [], state: 'connecting' })
  const supported = !!runId && typeof EventSource !== 'undefined'

  useEffect(() => {
    if (!runId || typeof EventSource === 'undefined') return
    const update = (change: (current: { events: RunEvent[]; state: LogState }) => { events: RunEvent[]; state: LogState }) =>
      setStore((current) => ({ runId, ...change(current.runId === runId ? current : { events: [], state: 'connecting' }) }))
    const source = new EventSource(`/api/v1/analysis-runs/${runId}/events`)
    source.onopen = () => update((c) => ({ ...c, state: c.state === 'ended' ? c.state : 'live' }))
    source.addEventListener('run-event', (message) => {
      let event: RunEvent
      try {
        event = JSON.parse((message as MessageEvent<string>).data) as RunEvent
      } catch {
        return
      }
      const finished = event.kind === 'RUN' && event.status === 'FINISHED'
      update((c) => {
        const known = c.events.some((e) => e.seq === event.seq)
        const sorted = known ? c.events : [...c.events, event].sort((a, b) => a.seq - b.seq)
        const kept = sorted.length > MAX_LOG_LINES ? sorted.slice(sorted.length - MAX_LOG_LINES) : sorted
        return { events: kept, state: finished ? 'ended' : c.state }
      })
      if (finished) source.close()
    })
    source.onerror = () => {
      // CLOSED means the browser will not retry (for example a 404 or a 401); CONNECTING means it is retrying
      const closed = source.readyState === EventSource.CLOSED
      update((c) => ({ ...c, state: c.state === 'ended' ? c.state : closed ? 'unavailable' : 'connecting' }))
    }
    return () => source.close()
  }, [runId])

  if (!supported) return { events: [], state: 'unavailable' }
  return store.runId === runId ? { events: store.events, state: store.state } : { events: [], state: 'connecting' }
}
