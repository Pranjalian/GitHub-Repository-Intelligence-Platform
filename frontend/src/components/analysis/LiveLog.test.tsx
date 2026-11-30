import { act, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { RunEvent } from '../../hooks/useRunEvents'
import LiveLog from './LiveLog'

/** A stand-in for the browser's EventSource that the test drives by hand (jsdom has none). */
class FakeEventSource {
  static instances: FakeEventSource[] = []
  static readonly CONNECTING = 0
  static readonly OPEN = 1
  static readonly CLOSED = 2
  readyState = 0
  closed = false
  onopen: (() => void) | null = null
  onerror: (() => void) | null = null
  private listeners = new Map<string, ((message: MessageEvent<string>) => void)[]>()
  constructor(readonly url: string) {
    FakeEventSource.instances.push(this)
  }
  addEventListener(type: string, listener: (message: MessageEvent<string>) => void) {
    this.listeners.set(type, [...(this.listeners.get(type) ?? []), listener])
  }
  close() {
    this.closed = true
    this.readyState = 2
  }
  open() {
    this.readyState = 1
    this.onopen?.()
  }
  emit(event: RunEvent) {
    for (const listener of this.listeners.get('run-event') ?? []) listener({ data: JSON.stringify(event) } as MessageEvent<string>)
  }
  fail(finalState: number) {
    this.readyState = finalState
    this.onerror?.()
  }
}

const event = (seq: number, over: Partial<RunEvent> = {}): RunEvent => ({
  seq,
  at: '2026-11-30T10:00:00Z',
  kind: 'RUN',
  level: 'INFO',
  message: `event ${seq}`,
  analyzerId: null,
  status: 'STARTED',
  durationMs: null,
  counts: {},
  ...over,
})

describe('LiveLog', () => {
  beforeEach(() => {
    FakeEventSource.instances = []
    vi.stubGlobal('EventSource', FakeEventSource)
  })
  afterEach(() => vi.unstubAllGlobals())

  it('connects to the run stream and shows phases and analyzer lines with status, duration and counts', () => {
    render(<LiveLog runId="run-1" />)
    const source = FakeEventSource.instances[0]
    expect(source.url).toBe('/api/v1/analysis-runs/run-1/events')
    expect(screen.getByText('Waiting for the first event...')).toBeInTheDocument()

    act(() => source.open())
    expect(screen.getByText('Live')).toBeInTheDocument()
    act(() => {
      source.emit(event(1, { message: 'Analysis started' }))
      source.emit(event(2, { kind: 'ANALYZER', message: 'pmd-analyzer: COMPLETED', analyzerId: 'pmd-analyzer', status: 'COMPLETED', durationMs: 5200, counts: { findings: 4 } }))
    })

    const log = screen.getByRole('log', { name: 'Run events' })
    expect(within(log).getByText('Analysis started')).toBeInTheDocument()
    const line = within(log).getByText(/pmd-analyzer: COMPLETED/).closest('li')!
    expect(line).toHaveTextContent('5.2s')
    expect(line).toHaveTextContent('4 findings')
    expect(screen.getByText(/no raw tool output/)).toBeInTheDocument()
  })

  it('keeps lines in order, ignores a replayed duplicate, and says Finished and closes at the finished line', () => {
    render(<LiveLog runId="run-1" />)
    const source = FakeEventSource.instances[0]
    act(() => {
      source.emit(event(2, { message: 'second' }))
      source.emit(event(1, { message: 'first' }))
      source.emit(event(2, { message: 'second' })) // a reconnect replays what it already had
    })
    const items = within(screen.getByRole('log')).getAllByRole('listitem')
    expect(items.map((i) => i.textContent)).toEqual([expect.stringContaining('first'), expect.stringContaining('second')])

    act(() => source.emit(event(3, { message: 'Analysis finished: COMPLETED', status: 'FINISHED' })))
    expect(screen.getByText('Finished')).toBeInTheDocument()
    expect(source.closed).toBe(true)
  })

  it('marks errors and warnings and closes the stream when the page goes away', () => {
    const { unmount } = render(<LiveLog runId="run-1" />)
    const source = FakeEventSource.instances[0]
    act(() => {
      source.emit(event(1, { level: 'ERROR', message: 'semgrep: FAILED' }))
      source.emit(event(2, { level: 'WARN', message: 'jacoco: NOT_CONFIGURED' }))
    })
    expect(screen.getByText('semgrep: FAILED').closest('li')).toHaveClass('text-[color:var(--t-failed-fg)]')
    expect(screen.getByText('jacoco: NOT_CONFIGURED').closest('li')).toHaveClass('text-[color:var(--t-warning-fg)]')
    unmount()
    expect(source.closed).toBe(true)
  })

  it('shows Connecting while the browser retries, and nothing at all when the stream cannot be had', () => {
    const { container } = render(<LiveLog runId="run-1" />)
    const source = FakeEventSource.instances[0]
    act(() => source.fail(FakeEventSource.CONNECTING))
    expect(screen.getByText('Connecting...')).toBeInTheDocument()
    act(() => source.fail(FakeEventSource.CLOSED)) // the browser gave up (404, 401)
    expect(container).toBeEmptyDOMElement()
  })

  it('renders nothing where the browser has no EventSource', () => {
    vi.unstubAllGlobals()
    vi.stubGlobal('EventSource', undefined)
    const { container } = render(<LiveLog runId="run-1" />)
    expect(container).toBeEmptyDOMElement()
  })
})
