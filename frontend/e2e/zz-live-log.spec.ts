import { expect, test } from '@playwright/test'

/**
 * The live analysis log in a real browser: a fresh analysis (forced rescan of the first analysed repository) is
 * opened on its progress page, and the Live log panel must receive the run's events over Server-Sent Events,
 * through the same proxy the app uses, and show the finished line. The progress page (and so the log) exists
 * only while a run is active, which is why this check starts one. A rescan replaces the repository's results,
 * so this file is named to run LAST (Playwright runs files alphabetically) and waits for the run to complete,
 * and the other checks are never disturbed. The stack must contain an analysed repository.
 */
test('the progress page streams the live log of a run to its finished line', async ({ page, request }) => {
  const problems: string[] = []
  page.on('console', (m) => {
    if (m.type() === 'error') problems.push(`console error: ${m.text().slice(0, 200)}`)
  })
  page.on('pageerror', (e) => problems.push(`page error: ${e.message}`))

  await page.goto('/')
  await expect(page.getByRole('list', { name: 'Repositories' }).getByRole('link').first()).toBeVisible()
  const repositoryUrl = await page.evaluate(async () => {
    const response = await fetch('/api/v1/repositories?size=1')
    return ((await response.json()) as { items: { canonicalUrl: string }[] }).items[0].canonicalUrl
  })
  const csrf = (await page.context().cookies()).find((c) => c.name === 'XSRF-TOKEN')?.value
  const response = await request.post('/api/v1/repositories/analyze', {
    data: { url: repositoryUrl, forceRescan: true },
    headers: csrf ? { 'X-XSRF-TOKEN': csrf } : {},
  })
  expect(response.ok(), `analyze answered ${response.status()}`).toBeTruthy()
  const run = (await response.json()) as { repositoryId: string; snapshotId: string; analysisRunId: string }

  await page.goto(`/repositories/${run.repositoryId}?snapshot=${run.snapshotId}&run=${run.analysisRunId}`)
  const log = page.getByRole('region', { name: 'Live log' })
  await expect(log).toBeVisible({ timeout: 30_000 })
  await expect(log.getByText('Analysis started')).toBeVisible({ timeout: 30_000 })
  await expect(log.getByText(/Analysis finished: /)).toBeVisible({ timeout: 120_000 })
  await expect(log.getByText('Finished', { exact: true })).toBeVisible()
  // one line per analyzer, with the secrets of the repository nowhere in it
  await expect(log.getByText(/-analyzer: COMPLETED/).first()).toBeVisible()
  expect(await log.innerText()).not.toMatch(/AKIA[0-9A-Z]{16}|BEGIN [A-Z ]*PRIVATE KEY/)
  expect(problems).toEqual([])
  // leave the stack as it was found: wait until the new run has completed before the next check starts
  await expect
    .poll(async () => (await (await request.get(`/api/v1/analysis-runs/${run.analysisRunId}`)).json()).completedAt, { timeout: 60_000 })
    .not.toBeNull()

  // after the run: the same address (what the person lands on after pressing Analyze) shows the report with the
  // run log already open and the whole log replayed, so it can still be read once the progress panel is gone
  await page.goto(`/repositories/${run.repositoryId}?snapshot=${run.snapshotId}&run=${run.analysisRunId}`)
  const runLog = page.getByRole('region', { name: 'Run log' })
  await expect(runLog).toBeVisible({ timeout: 30_000 })
  await expect(runLog.getByText('Analysis started')).toBeVisible()
  await expect(runLog.getByText(/Analysis finished: /)).toBeVisible()
  await expect(page.getByRole('region', { name: 'Capability matrix' })).toBeVisible()
  expect(problems).toEqual([])
})
