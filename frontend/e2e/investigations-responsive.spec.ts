import { expect, test } from '@playwright/test'

/**
 * Step 7.13 / Appendix C.9: the Investigations pages (start and history, report or progress, audit trail)
 * at 1440, 1024 and 390 px must not scroll the page horizontally.
 *
 * The stack must already contain an analysed repository. The start page is always checked. The report and
 * audit trail are checked for the first investigation in the commit's history; when there is none the test
 * starts a Top Risks run (it works with AI off) and waits for it to appear.
 */
const SIZES = [
  { width: 1440, height: 900 },
  { width: 1024, height: 800 },
  { width: 390, height: 844 },
]

for (const size of SIZES) {
  test(`investigation pages do not scroll horizontally at ${size.width}px`, async ({ page }) => {
    await page.setViewportSize(size)
    await page.goto('/')
    const link = page.getByRole('list', { name: 'Repositories' }).getByRole('link').first()
    await expect(link).toBeVisible()
    const href = (await link.getAttribute('href'))!

    const overflowOf = async (path: string) => {
      await page.goto(path)
      await page.waitForLoadState('networkidle')
      return page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
    }

    const start = `${href}/investigations`
    expect(await overflowOf(start), `${start} overflows`).toBeLessThanOrEqual(1)
    await expect(page.getByLabel(/Configured budget of Top Risks/)).toBeVisible()

    let reportLink = page.getByRole('link', { name: /^(View report|Partial report|Open progress)$/ }).first()
    if ((await reportLink.count()) === 0) {
      await page.getByRole('button', { name: /^Start Top Risks/ }).click()
      await page.waitForURL(/\/investigations\/[0-9a-f-]{36}$/)
      await page.goto(start)
      reportLink = page.getByRole('link', { name: /^(View report|Partial report|Open progress)$/ }).first()
    }
    await expect(reportLink).toBeVisible()
    const reportPath = (await reportLink.getAttribute('href'))!

    for (const path of [reportPath, `${reportPath}/audit`]) {
      expect(await overflowOf(path), `${path} overflows`).toBeLessThanOrEqual(1)
    }
  })
}
