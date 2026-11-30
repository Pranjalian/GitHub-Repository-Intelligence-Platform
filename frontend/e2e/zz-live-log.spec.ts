import { expect, test } from '@playwright/test'

/**
 * The analysis progress and the live log in a real browser, started the way a person starts them: on the first
 * repository's page, press Re-analyze. The page must switch to that run's progress (not keep showing the previous
 * finished report), the Live log must receive the run's events over Server-Sent Events, through the same proxy
 * the app uses, and show the finished line. Afterwards the same address shows the report with the Run log open and
 * the whole log replayed. A rescan replaces the repository's results, so this file is named to run LAST
 * (Playwright runs files alphabetically, one at a time) and waits for the run to complete, so the other checks are
 * never disturbed. The stack must contain an analysed repository.
 */
test('Re-analyze shows the new run\'s progress and live log, and the run log stays after it', async ({ page, request }) => {
  const problems: string[] = []
  page.on('console', (m) => {
    if (m.type() === 'error') problems.push(`console error: ${m.text().slice(0, 200)}`)
  })
  page.on('pageerror', (e) => problems.push(`page error: ${e.message}`))

  await page.goto('/')
  const row = page.getByRole('list', { name: 'Repositories' }).getByRole('link').first()
  await expect(row).toBeVisible()
  await page.goto((await row.getAttribute('href'))!)
  await expect(page.getByRole('region', { name: 'Capability matrix' })).toBeVisible()

  await page.getByRole('button', { name: 'Re-analyze' }).click()

  // the page follows the new run: its progress panel and live log appear, the old report is not what is shown
  await expect(page.getByRole('region', { name: 'Analysis progress' })).toBeVisible({ timeout: 30_000 })
  const log = page.getByRole('region', { name: 'Live log' })
  await expect(log).toBeVisible({ timeout: 30_000 })
  await expect(log.getByText('Analysis started')).toBeVisible({ timeout: 30_000 })
  await expect(log.getByText(/Analysis finished: /)).toBeVisible({ timeout: 120_000 })
  await expect(log.getByText('Finished', { exact: true })).toBeVisible()
  // one line per analyzer, with the secrets of the repository nowhere in it
  await expect(log.getByText(/-analyzer: COMPLETED/).first()).toBeVisible()
  expect(await log.innerText()).not.toMatch(/AKIA[0-9A-Z]{16}|BEGIN [A-Z ]*PRIVATE KEY/)

  // when the run ends the page switches to the new report, with the run log open and the whole log replayed
  const runLog = page.getByRole('region', { name: 'Run log' })
  await expect(runLog).toBeVisible({ timeout: 60_000 })
  await expect(runLog.getByText('Analysis started')).toBeVisible()
  await expect(runLog.getByText(/Analysis finished: /)).toBeVisible()
  await expect(page.getByRole('region', { name: 'Capability matrix' })).toBeVisible()

  // leave the stack as it was found: the run is complete before the next check starts
  const runId = new URL(page.url()).searchParams.get('run')
  expect(runId).toBeTruthy()
  await expect
    .poll(async () => (await (await request.get(`/api/v1/analysis-runs/${runId}`)).json()).completedAt, { timeout: 60_000 })
    .not.toBeNull()
  expect(problems).toEqual([])
})
