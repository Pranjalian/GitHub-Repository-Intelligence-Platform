import { QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { MemoryRouter, Route, Routes } from 'react-router'
import { axe } from 'vitest-axe'
import { describe, expect, it } from 'vitest'
import MainLayout from '../components/layout/MainLayout'
import { ThemeProvider } from '../lib/theme'
import InvestigationAuditPage from '../pages/InvestigationAuditPage'
import InvestigationReportRoute from '../pages/InvestigationReportPage'
import InvestigationsPage from '../pages/InvestigationsPage'
import { REPO_ID, SHA_NEW, SNAP_NEW, aiProvidersEnabled, repository, snapshot } from './fixtures'
import { RUN, auditPage, investigation, step, summary, types } from './investigationFixtures'
import { server } from './server'
import { makeQueryClient } from './utils'

const BASE = `/api/v1/repositories/${REPO_ID}`
const page = <T,>(items: T[]) => ({ items, page: 0, size: 50, totalElements: items.length, totalPages: 1 })

/** jsdom has no layout, so colour contrast is checked by the token test (styles/contrast.test.ts), as in a11y.test.tsx. */
const AXE = { rules: { 'color-contrast': { enabled: false } } }

async function expectNoViolations(container: HTMLElement) {
  const results = await axe(container, AXE)
  const summaryText = results.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.html.slice(0, 80)).join(' | ')}`)
  expect(summaryText).toEqual([])
}

function renderInShell(path: string, element: React.ReactElement, route: string) {
  return render(
    <ThemeProvider>
      <QueryClientProvider client={makeQueryClient()}>
        <MemoryRouter initialEntries={[path]}>
          <Routes>
            <Route element={<MainLayout />}>
              <Route path={route} element={element} />
            </Route>
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </ThemeProvider>,
  )
}

function stub(opts: { history?: ReturnType<typeof summary>[]; run?: ReturnType<typeof investigation> } = {}) {
  const history = opts.history ?? [
    summary({ id: 'a', status: 'COMPLETED' }),
    summary({ id: 'b', type: 'FULL_REVIEW', status: 'BUDGET_REACHED', partial: true, budgetReason: 'AI call cap reached: 12 of 12 calls used.', aiCalls: 12, maxAiCalls: 12 }),
    summary({ id: 'c', status: 'FAILED', failureReason: 'Interrupted by an application restart.' }),
    summary({ id: 'd', status: 'CANCELLED', partial: true }),
    summary({ id: 'e', status: 'RUNNING', durationMs: null, completedAt: null }),
  ]
  server.use(
    http.get('/api/v1/ai/providers', () => HttpResponse.json(aiProvidersEnabled)),
    http.get('/api/v1/repositories', () => HttpResponse.json({ ...page([repository()]), size: 20 })),
    http.get(BASE, () => HttpResponse.json(repository())),
    http.get(`${BASE}/snapshots`, () => HttpResponse.json(page([snapshot(SNAP_NEW, SHA_NEW, 'COMPLETED')]))),
    http.get('/api/v1/investigations/types', () => HttpResponse.json(types)),
    http.get(`${BASE}/snapshots/${SNAP_NEW}/investigations`, () => HttpResponse.json(history)),
    http.get(`/api/v1/investigations/${RUN}`, () => HttpResponse.json(opts.run ?? investigation())),
    http.get(`/api/v1/investigations/${RUN}/steps`, () => HttpResponse.json(auditPage([step(1), step(2, { engine: 'AI', toolId: 'ai.investigate-specialist', role: 'ARCHITECTURE', roleTitle: 'Architecture', outputText: 'The findings cluster in the service layer.' })]))),
  )
}

describe.each(['dark', 'light'])('accessibility (axe), investigations, %s theme', (theme) => {
  const setup = (opts: Parameters<typeof stub>[0] = {}) => {
    window.localStorage.setItem('repointel.theme', theme)
    stub(opts)
  }

  it('start and history, with every status in the ledger', { timeout: 20000 }, async () => {
    setup()
    const { container } = renderInShell(`/repositories/${REPO_ID}/investigations?snapshot=${SNAP_NEW}`, <InvestigationsPage />, '/repositories/:repositoryId/investigations')
    await screen.findByLabelText('Configured budget of Top Risks Investigation')
    await screen.findByText('Budget reached')
    await expectNoViolations(container)
  })

  it('start and history, empty ledger', { timeout: 20000 }, async () => {
    setup({ history: [] })
    const { container } = renderInShell(`/repositories/${REPO_ID}/investigations?snapshot=${SNAP_NEW}`, <InvestigationsPage />, '/repositories/:repositoryId/investigations')
    await screen.findByText('No investigations for this commit yet')
    await expectNoViolations(container)
  })

  it('progress while a run is active', { timeout: 20000 }, async () => {
    setup({ run: investigation({ status: 'RUNNING', report: null, ledgerHash: null, chainVerified: null, completedAt: null }) })
    const { container } = renderInShell(`/investigations/${RUN}`, <InvestigationReportRoute />, '/investigations/:investigationId')
    await screen.findByText('Steps by specialist')
    await expectNoViolations(container)
  })

  it('consolidated report', { timeout: 20000 }, async () => {
    setup()
    const { container } = renderInShell(`/investigations/${RUN}`, <InvestigationReportRoute />, '/investigations/:investigationId')
    await screen.findByRole('heading', { name: /Investigation Report/ })
    await expectNoViolations(container)
  })

  it('audit trail', { timeout: 20000 }, async () => {
    setup()
    const { container } = renderInShell(`/investigations/${RUN}/audit`, <InvestigationAuditPage />, '/investigations/:investigationId/audit')
    await screen.findByRole('heading', { name: /Investigation Audit Trail/ })
    await screen.findByText('ai.investigate-specialist')
    await expectNoViolations(container)
  })
})

describe('shell navigation on the investigation pages', () => {
  it.each([
    ['report', `/investigations/${RUN}`, <InvestigationReportRoute key="r" />, '/investigations/:investigationId'],
    ['audit trail', `/investigations/${RUN}/audit`, <InvestigationAuditPage key="a" />, '/investigations/:investigationId/audit'],
  ])('the %s keeps the repository items of the sidebar, taken from the investigation', async (_name, path, element, route) => {
    stub()
    renderInShell(path, element, route)
    const nav = await screen.findByRole('navigation', { name: 'Main' })
    for (const name of ['Code Search', 'Ask (Q&A)', 'Impact Analysis', 'Investigations']) {
      expect(await within(nav).findByRole('link', { name })).toBeInTheDocument()
    }
    expect(within(nav).getByRole('link', { name: 'Impact Analysis' })).toHaveAttribute('href', expect.stringContaining(`/repositories/${REPO_ID}/impact`))
  })
})
