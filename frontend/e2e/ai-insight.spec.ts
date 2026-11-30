import { expect, test, type Page } from '@playwright/test'

/**
 * Plan C.3 step 3: opens the AI settings page, the architecture page and an AI insight panel in a real
 * browser against a running stack, and fails on any console error, CSP violation or request to an external
 * origin. jsdom cannot see these: the MVP 2 CSP problem (black Mermaid diagrams) was invisible to unit tests.
 *
 * The stack must already contain an analysed Java repository (for example spring-petclinic).
 *
 * By default the model is NOT called: the insight request is answered by the test, so the run is
 * deterministic and spends no provider quota. What it proves is that the panel's browser path works
 * (button, request, rendering of the AI-generated card, Regenerate and Hide, CSP).
 * Set E2E_AI_LIVE=1 to also make ONE real call to the configured provider (it counts against the
 * free-tier quota); that test fails unless the provider returns an explanation.
 */
const LIVE = process.env.E2E_AI_LIVE === '1'

async function watch(page: Page, origin: string) {
  const problems: string[] = []
  page.on('console', (m) => {
    if (m.type() === 'error') problems.push(`console error: ${m.text().slice(0, 200)}`)
  })
  page.on('pageerror', (e) => problems.push(`page error: ${e.message}`))
  page.on('request', (r) => {
    const url = new URL(r.url())
    if (url.protocol.startsWith('http') && url.origin !== origin) problems.push(`external request: ${r.url()}`)
  })
  await page.addInitScript(() => {
    document.addEventListener('securitypolicyviolation', (e) => console.error(`CSP violation: ${e.violatedDirective} ${e.blockedURI}`))
  })
  return problems
}

async function firstRepositoryHref(page: Page) {
  await page.goto('/')
  const row = page.getByRole('list', { name: 'Repositories' }).getByRole('link').first()
  await expect(row).toBeVisible()
  const href = await row.getAttribute('href')
  expect(href).toMatch(/^\/repositories\/[0-9a-f-]{36}$/)
  return href!
}

/** Opens the architecture page and expands the first type row; returns the region holding its AI actions. */
async function openFirstTypeInsights(page: Page, href: string) {
  await page.goto(`${href}/arch`)
  await expect(page.getByRole('heading', { name: 'Application Architecture' })).toBeVisible()
  await page.getByRole('button', { name: /^Expand / }).first().click()
  const actions = page.getByLabel(/^AI insights for /).first()
  await expect(actions).toBeVisible()
  return actions
}

const CANNED_INSIGHT = {
  type: 'SUMMARIZE_MODULE',
  targetId: null,
  targetLabel: 'e2e module',
  status: 'OK',
  aiGenerated: true,
  explanation: 'E2E canned explanation: this module handles web requests.',
  structured: { keyPoints: ['E2E canned key point'] },
  provider: 'e2e-stub',
  model: 'e2e-model',
  promptVersion: 'e2e-1',
  fromCache: false,
  fallback: false,
  reason: null,
  evidence: [],
  withheldLines: 0,
  warnings: [],
  limitations: [],
  commitSha: null,
  generatedAt: '2026-11-30T10:00:00Z',
  setupGuideUrl: null,
}

test('AI settings page shows the AI status and provider list', async ({ page, baseURL }) => {
  const problems = await watch(page, new URL(baseURL!).origin)
  await page.goto('/settings/ai')
  await expect(page.getByText(/AI Insights:/)).toBeVisible()
  await expect(page.getByRole('region', { name: 'AI status' })).toBeVisible()
  await page.waitForLoadState('networkidle')
  expect(problems).toEqual([])
})

test('architecture page renders, and the Overview and a type row offer AI actions', async ({ page, baseURL }) => {
  const problems = await watch(page, new URL(baseURL!).origin)
  const href = await firstRepositoryHref(page)

  await page.goto(href)
  const summary = page.getByRole('region', { name: 'Module summary' })
  await expect(summary).toBeVisible()
  await expect(summary.getByText(/AI-generated/i)).toBeVisible()
  await expect(summary.getByRole('button', { name: /Summarize module|Asking/ })).toBeVisible()

  const actions = await openFirstTypeInsights(page, href)
  await expect(actions.getByRole('button', { name: /Explain class|Asking/ })).toBeVisible()
  await page.waitForLoadState('networkidle')
  expect(problems).toEqual([])
})

test('an insight panel shows an AI-generated answer, with Regenerate and Hide (model stubbed)', async ({ page, baseURL }) => {
  test.skip(LIVE, 'live mode runs the next test instead')
  const problems = await watch(page, new URL(baseURL!).origin)
  const requests: string[] = []
  // keep the real provider status, but make sure the button is enabled when no provider is configured here
  await page.route('**/api/v1/ai/providers', async (route) => {
    const response = await route.fetch()
    const body = await response.json()
    await route.fulfill({ response, json: body.available ? body : { ...body, enabled: true, available: true, unavailableReason: null } })
  })
  await page.route('**/insights', async (route) => {
    if (route.request().method() !== 'POST') return route.continue()
    requests.push(route.request().postData() ?? '')
    await route.fulfill({ json: CANNED_INSIGHT })
  })

  const href = await firstRepositoryHref(page)
  const actions = await openFirstTypeInsights(page, href)
  await actions.getByRole('button', { name: 'Explain class' }).click()

  const article = page.getByRole('article', { name: 'AI insight' })
  await expect(article).toBeVisible()
  await expect(article.getByText('AI-generated', { exact: false }).first()).toBeVisible()
  await expect(article.getByText('E2E canned explanation')).toBeVisible()

  await article.getByRole('button', { name: 'Regenerate' }).click()
  await expect(article).toBeVisible()
  expect(requests.length).toBe(2)
  expect(requests[1]).toContain('"refresh":true')

  await actions.getByRole('button', { name: 'Hide' }).first().click()
  await expect(article).toBeHidden()
  expect(problems).toEqual([])
})

test('LIVE: one real insight call returns an AI-generated explanation', async ({ page, baseURL }) => {
  test.skip(!LIVE, 'set E2E_AI_LIVE=1 to make one real provider call (uses quota)')
  test.setTimeout(150_000)
  const problems = await watch(page, new URL(baseURL!).origin)
  const href = await firstRepositoryHref(page)
  const actions = await openFirstTypeInsights(page, href)
  const button = actions.getByRole('button', { name: 'Explain class' })
  await expect(button, 'AI must be configured and available for the live check').toBeEnabled()
  await button.click()
  const article = page.getByRole('article', { name: 'AI insight' })
  await expect(article, 'the provider should return a valid explanation (check /settings/ai for the reason)').toBeVisible({ timeout: 120_000 })
  await expect(article.getByText(/AI-generated/i).first()).toBeVisible()
  expect(problems).toEqual([])
})
