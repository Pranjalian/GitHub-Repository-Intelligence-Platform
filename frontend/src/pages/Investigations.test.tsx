import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router'
import { describe, expect, it } from 'vitest'
import { reportToMarkdown } from '../components/investigations/exportReport'
import { REPO_ID, SNAP_NEW, SHA_NEW, aiProvidersDisabled, aiProvidersEnabled, repository, snapshot } from '../test/fixtures'
import { LEDGER, PLANTED_SECRET, RUN, auditPage, investigation, priority, report, step, summary, types } from '../test/investigationFixtures'
import { server } from '../test/server'
import { LocationDisplay, makeQueryClient, renderPage } from '../test/utils'
import InvestigationAuditPage from './InvestigationAuditPage'
import InvestigationReportRoute from './InvestigationReportPage'
import InvestigationsPage from './InvestigationsPage'

const BASE = `/api/v1/repositories/${REPO_ID}`
const page = <T,>(items: T[]) => ({ items, page: 0, size: 50, totalElements: items.length, totalPages: 1 })
const startRoute = { path: '/repositories/:repositoryId/investigations', initialEntry: `/repositories/${REPO_ID}/investigations?snapshot=${SNAP_NEW}` }

function stubRepository(history = [summary()], aiEnabled = false) {
  server.use(
    http.get(BASE, () => HttpResponse.json(repository())),
    http.get(`${BASE}/snapshots`, () => HttpResponse.json(page([snapshot(SNAP_NEW, SHA_NEW, 'COMPLETED')]))),
    http.get('/api/v1/investigations/types', () => HttpResponse.json(types)),
    http.get(`${BASE}/snapshots/${SNAP_NEW}/investigations`, () => HttpResponse.json(history)),
    http.get('/api/v1/ai/providers', () => HttpResponse.json(aiEnabled ? aiProvidersEnabled : aiProvidersDisabled)),
  )
}

describe('Investigations start and history', () => {
  it('shows the configured budgets of each type, the specialist pool and the read-only note', { timeout: 15000 }, async () => {
    stubRepository()
    renderPage(<InvestigationsPage />, startRoute)

    const budget = await screen.findByLabelText('Configured budget of Top Risks Investigation')
    expect(within(budget).getByText('6')).toBeInTheDocument()
    expect(within(budget).getByText('40,000')).toBeInTheDocument()
    expect(within(budget).getByText('40')).toBeInTheDocument()
    const full = screen.getByLabelText('Configured budget of Full Review Investigation')
    expect(within(full).getByText('90,000')).toBeInTheDocument()
    expect(screen.getByText('Recommended')).toBeInTheDocument()
    expect(screen.getByText('All 8 specialists')).toBeInTheDocument()
    expect(screen.getByText(/All specialists use read-only tools/)).toBeInTheDocument()
    expect(screen.getByText('Sec & Vulnerability')).toBeInTheDocument()
  })

  it('with AI off keeps Start enabled and says the summary is deterministic only', async () => {
    stubRepository()
    renderPage(<InvestigationsPage />, startRoute)

    const starts = await screen.findAllByRole('button', { name: /^Start / })
    expect(starts.every((b) => !b.hasAttribute('disabled'))).toBe(true)
    expect(screen.getAllByText(/AI synthesis unavailable: deterministic summary only/).length).toBe(2)
    expect(screen.getByText('AI unavailable')).toBeInTheDocument()
  })

  it('lists the history of the commit with every status, including a budget stop, and the empty state', async () => {
    stubRepository([
      summary({ id: 'a', status: 'COMPLETED' }),
      summary({ id: 'b', type: 'FULL_REVIEW', status: 'BUDGET_REACHED', partial: true, budgetReason: 'AI call cap reached: 12 of 12 calls used.', aiCalls: 12, maxAiCalls: 12 }),
      summary({ id: 'c', status: 'FAILED', failureReason: 'Interrupted by an application restart.' }),
      summary({ id: 'd', status: 'CANCELLED', partial: true }),
      summary({ id: 'e', status: 'RUNNING', durationMs: null, completedAt: null }),
    ])
    renderPage(<InvestigationsPage />, startRoute)

    expect(await screen.findByText('Budget reached')).toBeInTheDocument()
    expect(screen.getByText(/AI call cap reached: 12 of 12 calls used\. Partial findings saved\./)).toBeInTheDocument()
    expect(screen.getByText('Failed')).toBeInTheDocument()
    expect(screen.getByText('Cancelled')).toBeInTheDocument()
    expect(screen.getByText('Running')).toBeInTheDocument()
    expect(screen.getAllByRole('link', { name: 'Audit trail' })).toHaveLength(5)
    expect(screen.getAllByRole('link', { name: 'Partial report' }).length).toBeGreaterThanOrEqual(2)
    expect(screen.getByRole('link', { name: 'Open progress' })).toHaveAttribute('href', '/investigations/e')
  })

  it('shows an empty ledger for a commit without investigations', async () => {
    stubRepository([])
    renderPage(<InvestigationsPage />, startRoute)
    expect(await screen.findByText('No investigations for this commit yet')).toBeInTheDocument()
  })

  it('starts an investigation and navigates to its progress', async () => {
    stubRepository([])
    let requested: unknown = null
    server.use(
      http.post(`${BASE}/snapshots/${SNAP_NEW}/investigations`, async ({ request }) => {
        requested = await request.json()
        return HttpResponse.json(summary({ status: 'QUEUED' }), { status: 202 })
      }),
    )
    renderPage(<InvestigationsPage />, { ...startRoute, extraRoutes: undefined })

    await userEvent.click(await screen.findByRole('button', { name: 'Start Top Risks Investigation' }))

    await waitFor(() => expect(requested).toEqual({ type: 'TOP_RISKS', provider: null }))
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent(`/investigations/${RUN}`))
  })
})

const reportRoute = { path: '/investigations/:investigationId', initialEntry: `/investigations/${RUN}` }

describe('Investigation progress', () => {
  it('shows the budget meters, the steps by specialist and cancels after a confirmation', async () => {
    let cancelled = 0
    server.use(
      http.get(`/api/v1/investigations/${RUN}`, () => HttpResponse.json(investigation({ status: 'RUNNING', report: null, ledgerHash: null, chainVerified: null, completedAt: null }))),
      http.post(`/api/v1/investigations/${RUN}/cancel`, () => {
        cancelled += 1
        return HttpResponse.json(summary({ status: 'RUNNING' }), { status: 202 })
      }),
    )
    renderPage(<InvestigationReportRoute />, reportRoute)

    expect(await screen.findByText('Steps by specialist')).toBeInTheDocument()
    expect(screen.getByLabelText('AI calls: 5 of 6')).toBeInTheDocument()
    expect(screen.getByLabelText('Tool invocations: 9 of 40')).toBeInTheDocument()
    expect(screen.getByText('Queued')).toBeInTheDocument()
    expect(screen.getAllByText('Running').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('architecture.report')).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(screen.getByText(/Stop this investigation\?/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Yes, cancel' }))
    await waitFor(() => expect(cancelled).toBe(1))
  })

  it('shows Cancelling... once the cancel has been requested', async () => {
    server.use(http.get(`/api/v1/investigations/${RUN}`, () => HttpResponse.json(investigation({ status: 'RUNNING', cancelRequested: true, report: null, ledgerHash: null, chainVerified: null }))))
    renderPage(<InvestigationReportRoute />, reportRoute)
    expect(await screen.findByRole('button', { name: 'Cancelling...' })).toBeDisabled()
  })

  it('updates while polling and switches to the report when the run ends', async () => {
    let calls = 0
    server.use(
      http.get(`/api/v1/investigations/${RUN}`, () => {
        calls += 1
        return HttpResponse.json(calls < 2 ? investigation({ status: 'RUNNING', report: null, ledgerHash: null, chainVerified: null }) : investigation())
      }),
    )
    renderPage(<InvestigationReportRoute />, reportRoute)

    expect(await screen.findByText('Steps by specialist')).toBeInTheDocument()
    expect(await screen.findByRole('heading', { name: 'Investigation Report: Top Risks Investigation' }, { timeout: 6000 })).toBeInTheDocument()
  }, 10000)
})

describe('Investigation report', () => {
  function stubReport(data = investigation()) {
    server.use(http.get(`/api/v1/investigations/${RUN}`, () => HttpResponse.json(data)))
  }

  it('keeps deterministic facts and AI statements visibly apart and counts them', async () => {
    stubReport()
    renderPage(<InvestigationReportRoute />, reportRoute)

    expect(await screen.findByText(/1 deterministic facts · 1 AI-written statements/)).toBeInTheDocument()
    const ai = document.querySelectorAll('[data-origin="AI"]')
    const deterministic = document.querySelectorAll('[data-origin="DETERMINISTIC"]')
    expect(ai.length).toBeGreaterThanOrEqual(2)
    expect(deterministic.length).toBe(1)
    expect(within(deterministic[0] as HTMLElement).queryByText('AI-written')).toBeNull()
    expect(within(ai[0] as HTMLElement).getByText('AI-written')).toBeInTheDocument()
  })

  it('shows "Not checked" for vulnerabilities and "Unavailable" for coverage instead of a number', async () => {
    stubReport()
    renderPage(<InvestigationReportRoute />, reportRoute)

    expect(await screen.findByText('Not checked')).toBeInTheDocument()
    expect(screen.getByText('Unavailable')).toBeInTheDocument()
    expect(screen.getByText('Not analyzed')).toBeInTheDocument()
    expect(screen.queryByText('0%')).toBeNull()
  })

  it('shows the priority model, pages the cards beyond three and exposes the factors of a score', async () => {
    stubReport()
    renderPage(<InvestigationReportRoute />, reportRoute)

    expect(await screen.findByText(/score = severity \+ confidence/)).toBeInTheDocument()
    expect(screen.getAllByRole('heading', { level: 3, name: /Risk number/ })).toHaveLength(3)
    expect(screen.getByText('Fix this first.')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /Show more risks \(1 left\)/ }))
    expect(screen.getAllByRole('heading', { level: 3, name: /Risk number/ })).toHaveLength(4)
    expect(screen.getAllByText('Required remedy').length).toBeGreaterThan(0)
    expect(screen.getAllByRole('link', { name: /Open evidence: finding/ })[0].getAttribute('href')).toContain(`/repositories/${REPO_ID}?tab=security`)
  })

  it('marks a partial report and lists specialists that were unavailable with their reason', async () => {
    stubReport(investigation({ status: 'BUDGET_REACHED', partial: true, report: report({ status: 'PARTIAL', partialReason: 'Tool invocation cap reached: 4 tool calls used.' }) }))
    renderPage(<InvestigationReportRoute />, reportRoute)

    expect(await screen.findByText(/Tool invocation cap reached: 4 tool calls used\./)).toBeInTheDocument()
    expect(screen.getByText('Partial')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Expand all' }))
    expect(screen.getByText('No architecture analyzer applies.')).toBeInTheDocument()
    expect(screen.getByText('UNAVAILABLE')).toBeInTheDocument()
    expect(screen.getByText('1 ISSUE')).toBeInTheDocument()
  })

  it('without AI statements shows no AI styling and says why', async () => {
    stubReport(
      investigation({
        report: report({
          executiveAbstract: { statements: [{ text: 'Scope: octo/demo.', origin: 'DETERMINISTIC', evidence: [] }], deterministicFacts: 1, aiStatements: 0 },
          priorities: [priority(1)],
          provenance: { deterministic: [], aiReasoning: [] },
          ai: { status: 'UNAVAILABLE', reason: 'AI is disabled (ai.enabled=false).', provider: null, model: null, promptVersion: 'v1', calls: 0, tokens: 0 },
        }),
      }),
    )
    renderPage(<InvestigationReportRoute />, reportRoute)

    expect(await screen.findByText(/1 deterministic facts · 0 AI-written statements/)).toBeInTheDocument()
    expect(document.querySelectorAll('[data-origin="AI"]').length).toBe(0)
    expect(screen.getByText(/No AI reasoning in this report \(AI is disabled/)).toBeInTheDocument()
  })

  it('exports Markdown that labels AI text and keeps the commands as text', () => {
    const markdown = reportToMarkdown(investigation())
    expect(markdown).toContain('# Investigation Report: Top Risks Investigation')
    expect(markdown).toContain('[AI-written] Address the credential first.')
    expect(markdown).toContain('[Deterministic] Scope: octo/demo')
    expect(markdown).toContain("`./mvnw -B test -Dtest='Audit*'`")
    expect(markdown).toContain('shown, never executed'.replace('shown', 'Shown').replace('Shown', 'Suggested verification (shown'))
  })

  it('renders model text as plain Markdown: no HTML, no links, no images', async () => {
    stubReport(
      investigation({
        report: report({
          executiveAbstract: {
            statements: [{ text: 'Look <img src=x onerror=alert(1)> [click](https://evil.example) ![i](https://evil.example/a.png)', origin: 'AI', evidence: [] }],
            deterministicFacts: 0,
            aiStatements: 1,
          },
        }),
      }),
    )
    const { container } = renderPage(<InvestigationReportRoute />, reportRoute)

    await screen.findByText(/Look/)
    expect(container.querySelector('img')).toBeNull()
    expect(container.querySelector('a[href="https://evil.example"]')).toBeNull()
  })
})

const auditRoute = { path: '/investigations/:investigationId/audit', initialEntry: `/investigations/${RUN}/audit` }

describe('Investigation audit trail', () => {
  const aiStep = step(2, {
    engine: 'AI',
    toolId: 'ai.investigate-specialist',
    role: 'ARCHITECTURE',
    roleTitle: 'Architecture',
    inputTokens: 900,
    outputTokens: 60,
    ai: { provider: 'ollama', model: 'test-model', temperature: 0.2, promptVersion: 'investigate-specialist.v1', promptHash: 'cd'.repeat(32), cache: 'MISS', evidenceTokensEstimated: 640 },
    outputText: 'The findings cluster in the service layer.',
  })

  function stubAudit(data = investigation(), items = [step(1), aiStep]) {
    const requests: string[] = []
    server.use(
      http.get(`/api/v1/investigations/${RUN}`, () => HttpResponse.json(data)),
      http.get(`/api/v1/investigations/${RUN}/steps`, ({ request }) => {
        requests.push(new URL(request.url).search)
        return HttpResponse.json(auditPage(items, { roleCounts: { SECURITY: 1, ARCHITECTURE: 1 } }))
      }),
    )
    return requests
  }

  it('shows the sealed hash line, the stat cards, deterministic and AI rows with their details', async () => {
    stubAudit()
    renderPage(<InvestigationAuditPage />, auditRoute)

    expect(await screen.findByText('Sealed record')).toBeInTheDocument()
    expect(screen.getAllByText(LEDGER).length).toBeGreaterThan(0)
    expect(await screen.findByText('Write invocations')).toBeInTheDocument()
    expect(screen.getByText('DETERMINISTIC')).toBeInTheDocument()
    expect(screen.getByText('AI specialist')).toBeInTheDocument()
    const details = screen.getByLabelText('AI call details')
    expect(within(details).getByText('test-model')).toBeInTheDocument()
    expect(within(details).getByText('MISS')).toBeInTheDocument()
    expect(within(details).getByText('cdcdcdcdcdcdcdcd')).toBeInTheDocument()
    expect(screen.getByText('2 of 2 events verified')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Export CSV/ })).toHaveAttribute('href', `/api/v1/investigations/${RUN}/audit?format=csv`)
  })

  it('shows "Recorded", never "Sealed", when the chain is not verified, and a warning when it fails', async () => {
    stubAudit(investigation({ chainVerified: null, ledgerHash: null, status: 'RUNNING' }))
    const first = renderPage(<InvestigationAuditPage />, auditRoute)
    expect(await screen.findByText('Recorded')).toBeInTheDocument()
    expect(screen.queryByText('Sealed record')).toBeNull()
    first.unmount()

    stubAudit(investigation({ chainVerified: false }))
    renderPage(<InvestigationAuditPage />, auditRoute)
    expect(await screen.findByText(/Hash chain does not verify/)).toBeInTheDocument()
    expect(screen.queryByText('Sealed record')).toBeNull()
  })

  it('filters by specialist, tool type and text, and pages', async () => {
    const requests = stubAudit()
    renderPage(<InvestigationAuditPage />, auditRoute)

    await screen.findByText('Sealed record')
    await userEvent.click(await screen.findByRole('button', { name: /Arch/ }))
    await waitFor(() => expect(requests.some((r) => r.includes('role=ARCHITECTURE'))).toBe(true))
    await userEvent.click(screen.getByRole('button', { name: 'AI' }))
    await waitFor(() => expect(requests.some((r) => r.includes('engine=AI'))).toBe(true))
    await userEvent.type(screen.getByLabelText('Search step inputs'), 'SECURITY')
    await waitFor(() => expect(requests.some((r) => r.includes('q=SECURITY'))).toBe(true))
    expect(screen.getByLabelText('Audit steps')).toBeInTheDocument()
  })

  it('shows only what the API returned: a secret that is not in the stored fields never appears', async () => {
    const redacted = step(3, { inputs: { query: '[REDACTED]' }, outputText: 'credential [REDACTED] found' })
    // a raw prompt that an earlier version might have kept; the page has no field for it
    const withRaw = { ...redacted, rawPrompt: `key ${PLANTED_SECRET}` } as typeof redacted
    stubAudit(investigation(), [withRaw])
    const { container } = renderPage(<InvestigationAuditPage />, auditRoute)

    await screen.findByText(/credential \[REDACTED\] found/)
    expect(container.textContent).not.toContain(PLANTED_SECRET)
  })
})

describe('Investigations flow', () => {
  it('goes from the start page to the progress, the report and the audit trail', async () => {
    stubRepository([])
    let polls = 0
    server.use(
      http.post(`${BASE}/snapshots/${SNAP_NEW}/investigations`, () => HttpResponse.json(summary({ status: 'QUEUED' }), { status: 202 })),
      http.get(`/api/v1/investigations/${RUN}`, () => {
        polls += 1
        return HttpResponse.json(polls < 2 ? investigation({ status: 'RUNNING', report: null, ledgerHash: null, chainVerified: null }) : investigation())
      }),
      http.get(`/api/v1/investigations/${RUN}/steps`, () => HttpResponse.json(auditPage([step(1)]))),
    )
    render(
      <QueryClientProvider client={makeQueryClient()}>
        <MemoryRouter initialEntries={[startRoute.initialEntry]}>
          <Routes>
            <Route path={startRoute.path} element={<InvestigationsPage />} />
            <Route path="/investigations/:investigationId" element={<InvestigationReportRoute />} />
            <Route path="/investigations/:investigationId/audit" element={<InvestigationAuditPage />} />
          </Routes>
          <LocationDisplay />
        </MemoryRouter>
      </QueryClientProvider>,
    )

    await userEvent.click(await screen.findByRole('button', { name: 'Start Top Risks Investigation' }))
    expect(await screen.findByText('Steps by specialist')).toBeInTheDocument()
    expect(await screen.findByRole('heading', { name: /Investigation Report/ }, { timeout: 6000 })).toBeInTheDocument()
    await userEvent.click(screen.getByRole('link', { name: /Open the audit trail/ }))
    expect(await screen.findByRole('heading', { name: 'Investigation Audit Trail' })).toBeInTheDocument()
    expect(screen.getByTestId('location')).toHaveTextContent(`/investigations/${RUN}/audit`)
  }, 15000)
})
