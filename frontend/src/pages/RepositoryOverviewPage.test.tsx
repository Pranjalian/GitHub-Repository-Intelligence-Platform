import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, vi } from 'vitest'
import {
  REPO_ID,
  RUN_ID,
  SHA_NEW,
  SHA_OLD,
  SNAP_NEW,
  SNAP_OLD,
  repository,
  report,
  run,
  snapshot,
} from '../test/fixtures'
import { server } from '../test/server'
import { renderPage } from '../test/utils'
import RepositoryOverviewPage from './RepositoryOverviewPage'

const ROUTE = '/repositories/:repositoryId'

function stubRepository(snapshots = [snapshot(SNAP_NEW, SHA_NEW, 'COMPLETED'), snapshot(SNAP_OLD, SHA_OLD, 'COMPLETED')]) {
  const requestedReports: string[] = []
  server.use(
    http.get(`/api/v1/repositories/${REPO_ID}`, () => HttpResponse.json(repository(snapshots[0]))),
    http.get(`/api/v1/repositories/${REPO_ID}/snapshots`, () =>
      HttpResponse.json({ items: snapshots, page: 0, size: 50, totalElements: snapshots.length, totalPages: 1 }),
    ),
    http.get(`/api/v1/repositories/${REPO_ID}/reports/:snapshotId`, ({ params }) => {
      const id = params.snapshotId as string
      requestedReports.push(id)
      return HttpResponse.json(report(id, id === SNAP_NEW ? SHA_NEW : SHA_OLD))
    }),
  )
  return requestedReports
}

function renderOverview(search = '') {
  return renderPage(<RepositoryOverviewPage pollIntervalMs={25} />, {
    path: ROUTE,
    initialEntry: `/repositories/${REPO_ID}${search}`,
  })
}

describe('RepositoryOverviewPage', () => {
  it('shows the header, tech stack, structure, capability matrix and limitations of the latest completed snapshot', async () => {
    const requested = stubRepository()
    renderOverview()

    expect(await screen.findByRole('heading', { name: 'octo/demo' })).toBeInTheDocument()
    expect(await screen.findByRole('region', { name: 'Technology stack' })).toBeInTheDocument()
    expect(screen.getByTitle(SHA_NEW)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: `Copy SHA ${SHA_NEW}` })).toBeInTheDocument()
    const tech = screen.getByRole('region', { name: 'Technology stack' })
    expect(within(tech).getByText('Java')).toBeInTheDocument()
    expect(within(tech).getAllByText('Likely').length).toBeGreaterThan(0)
    expect(within(tech).getAllByText('Detected').length).toBeGreaterThan(0)
    expect(screen.getByRole('region', { name: 'Structure' })).toHaveTextContent('12 files')
    expect(screen.getByRole('region', { name: 'Capability matrix' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Limitations' })).toHaveTextContent('semgrep is not installed')
    expect(requested).toEqual([SNAP_NEW])
  })

  it('does not render fake panels for categories that are not implemented', async () => {
    stubRepository()
    renderOverview()

    await screen.findByRole('region', { name: 'Capability matrix' })
    expect(screen.queryByText(/code quality findings/i)).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: /security/i })).not.toBeInTheDocument()
  })

  it('switches the report request to the chosen snapshot and puts it in the URL', async () => {
    const requested = stubRepository()
    renderOverview()
    await screen.findByRole('region', { name: 'Technology stack' })

    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Snapshot' }), SNAP_OLD)

    await waitFor(() => expect(requested).toContain(SNAP_OLD))
    expect(await screen.findByTitle(SHA_OLD)).toBeInTheDocument()
    expect(screen.getByTestId('location')).toHaveTextContent(`?snapshot=${SNAP_OLD}`)
  })

  it('honours ?snapshot= in the URL', async () => {
    const requested = stubRepository()
    renderOverview(`?snapshot=${SNAP_OLD}`)

    expect(await screen.findByTitle(SHA_OLD)).toBeInTheDocument()
    await waitFor(() => expect(requested).toEqual([SNAP_OLD]))
  })

  it('defaults to the latest completed snapshot when the newest one is still running', async () => {
    const requested = stubRepository([snapshot(SNAP_NEW, SHA_NEW, 'ANALYZING'), snapshot(SNAP_OLD, SHA_OLD, 'COMPLETED')])
    server.use(http.get(`/api/v1/analysis-runs/${RUN_ID}`, () => HttpResponse.json(run('ANALYZING', { phase: 'ANALYZING' }))))
    renderOverview()

    expect(await screen.findByTitle(SHA_OLD)).toBeInTheDocument()
    await waitFor(() => expect(requested).toEqual([SNAP_OLD]))
  })

  it('shows live progress for a run that has not completed, not a report', async () => {
    const requested = stubRepository([snapshot(SNAP_NEW, SHA_NEW, 'INGESTING')])
    server.use(http.get(`/api/v1/analysis-runs/${RUN_ID}`, () => HttpResponse.json(run('INGESTING', { phase: 'INGESTING' }))))
    renderOverview(`?snapshot=${SNAP_NEW}&run=${RUN_ID}`)

    expect(await screen.findByRole('region', { name: 'Analysis progress' })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Capability matrix' })).not.toBeInTheDocument()
    expect(requested).toEqual([])
  })

  it('shows an empty state when the repository has no snapshots', async () => {
    stubRepository([])
    renderOverview()

    expect(await screen.findByText('Nothing analyzed yet')).toBeInTheDocument()
  })
})

describe('Re-analyze', () => {
  it('switches the page to the progress of the new run instead of the previous finished report', async () => {
    let started = false
    const analyzing = { ...snapshot(SNAP_NEW, SHA_NEW, 'ANALYZING') }
    server.use(
      http.get(`/api/v1/repositories/${REPO_ID}`, () => HttpResponse.json(repository(started ? analyzing : snapshot(SNAP_NEW, SHA_NEW, 'COMPLETED')))),
      // the list is what the page reads the latest run from: it changes only after the new run was submitted
      http.get(`/api/v1/repositories/${REPO_ID}/snapshots`, () => {
        const items = [started ? analyzing : snapshot(SNAP_NEW, SHA_NEW, 'COMPLETED')]
        return HttpResponse.json({ items, page: 0, size: 50, totalElements: 1, totalPages: 1 })
      }),
      http.get(`/api/v1/repositories/${REPO_ID}/reports/:snapshotId`, () => HttpResponse.json(report(SNAP_NEW, SHA_NEW))),
      http.post('/api/v1/repositories/analyze', () => {
        started = true
        return HttpResponse.json({ repositoryId: REPO_ID, snapshotId: SNAP_NEW, analysisRunId: RUN_ID, commitSha: SHA_NEW, reused: false }, { status: 202 })
      }),
      http.get(`/api/v1/analysis-runs/${RUN_ID}`, () => HttpResponse.json(run('ANALYZING', { phase: 'ANALYZING' }))),
    )
    renderOverview()
    expect(await screen.findByRole('region', { name: 'Capability matrix' })).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Re-analyze' }))

    expect(await screen.findByRole('region', { name: 'Analysis progress' })).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByRole('region', { name: 'Capability matrix' })).not.toBeInTheDocument())
  })
})

describe('run log after the run has finished', () => {
  const sources: { url: string; emit: (data: object) => void; closed: boolean }[] = []

  class FakeEventSource {
    static CLOSED = 2
    readyState = 1
    onopen: (() => void) | null = null
    onerror: (() => void) | null = null
    private listeners: ((m: MessageEvent<string>) => void)[] = []
    private entry: { url: string; emit: (data: object) => void; closed: boolean }
    constructor(url: string) {
      this.entry = { url, closed: false, emit: (data) => this.listeners.forEach((l) => l({ data: JSON.stringify(data) } as MessageEvent<string>)) }
      sources.push(this.entry)
    }
    addEventListener(_type: string, listener: (m: MessageEvent<string>) => void) {
      this.listeners.push(listener)
    }
    close() {
      this.entry.closed = true
    }
  }

  afterEach(() => {
    sources.length = 0
    vi.unstubAllGlobals()
  })

  const finishedLine = { seq: 1, at: '2026-11-19T10:00:00Z', kind: 'RUN', level: 'INFO', message: 'Analysis started', analyzerId: null, status: 'STARTED', durationMs: null, counts: {} }

  it('is collapsed on a plain visit and opens no stream until asked', async () => {
    vi.stubGlobal('EventSource', FakeEventSource)
    stubRepository()
    renderOverview()

    const details = (await screen.findByText('Run log')).closest('details')!
    expect(details).not.toHaveAttribute('open')
    expect(sources).toHaveLength(0)

    await userEvent.click(screen.getByText('Run log'))
    await waitFor(() => expect(sources).toHaveLength(1))
    expect(sources[0].url).toBe(`/api/v1/analysis-runs/${RUN_ID}/events`)
    act(() => sources[0].emit(finishedLine))
    expect(await screen.findByText('Analysis started')).toBeInTheDocument()
  })

  it('is open from the start right after the run was submitted (?run= is the report run), replaying the log', async () => {
    vi.stubGlobal('EventSource', FakeEventSource)
    stubRepository()
    renderOverview(`?snapshot=${SNAP_NEW}&run=${RUN_ID}`)

    const details = (await screen.findAllByText('Run log'))[0].closest('details')!
    expect(details).toHaveAttribute('open')
    await waitFor(() => expect(sources).toHaveLength(1))
    act(() => sources[0].emit(finishedLine))
    expect(await screen.findByText('Analysis started')).toBeInTheDocument()
  })

  it('is only on the Overview tab', async () => {
    vi.stubGlobal('EventSource', FakeEventSource)
    const requested = stubRepository()
    renderOverview('?tab=code-quality')
    // the report has loaded (its tab is showing) before we look for the log
    await waitFor(() => expect(requested).toContain(SNAP_NEW))
    await screen.findByTitle(SHA_NEW)
    expect(screen.queryByText('Run log')).toBeNull()
  })
})
