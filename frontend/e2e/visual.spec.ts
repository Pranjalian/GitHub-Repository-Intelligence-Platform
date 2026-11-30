import { expect, test, type Page } from '@playwright/test'

/**
 * Visual regression (plan C.7): a full-page screenshot of every main screen in both themes, compared with a
 * committed baseline. It is opt-in (E2E_VISUAL=1), because a screenshot depends on the operating system's font
 * rendering: Playwright keeps one baseline per platform (`-linux`, `-win32`, `-darwin` in the file name), and
 * the baselines that count are the Linux ones made by the CI workflow (.github/workflows/browser-check.yml,
 * "Update screenshot baselines"). Run locally against your own platform's baselines only after creating them
 * with `E2E_VISUAL=1 pnpm e2e e2e/visual.spec.ts --update-snapshots`.
 *
 * Time-dependent text ("Analyzed 3 minutes ago", durations) and the commit SHA are masked, so two runs of the
 * same build on the same analysis compare equal. The stack must contain the analysed spring-petclinic.
 */
test.skip(process.env.E2E_VISUAL !== '1', 'set E2E_VISUAL=1 to compare screenshots with the baselines')

const VOLATILE = [
  /\b(\d+|a few|an?) (second|minute|hour|day|week|month)s? ago\b/i,
  /\bjust now\b/i,
  /^\d+(\.\d+)?\s?(ms|s|min|m)$/,
  /\b[0-9a-f]{7}\b/,
]

async function settle(page: Page) {
  await page.waitForLoadState('networkidle')
  // web fonts and diagrams must have finished, or the screenshot is of a half-drawn page
  await page.evaluate(() => document.fonts.ready)
}

function masks(page: Page) {
  return [page.locator('time'), ...VOLATILE.map((pattern) => page.getByText(pattern))]
}

for (const theme of ['dark', 'light'] as const) {
  test(`screens look as in the baseline (${theme} theme)`, async ({ page }) => {
    await page.addInitScript((t) => window.localStorage.setItem('repointel.theme', t), theme)
    const shot = async (name: string) => {
      await settle(page)
      await expect(page).toHaveScreenshot(`${theme}-${name}.png`, {
        fullPage: true,
        animations: 'disabled',
        caret: 'hide',
        mask: masks(page),
        maxDiffPixelRatio: 0.01,
      })
    }

    await page.goto('/')
    const row = page.getByRole('list', { name: 'Repositories' }).getByRole('link').first()
    await expect(row).toBeVisible()
    await shot('dashboard')
    const href = (await row.getAttribute('href'))!

    await page.goto(href)
    await expect(page.getByRole('region', { name: 'Capability matrix' })).toBeVisible()
    await shot('overview')

    for (const tab of ['dependencies', 'code-quality', 'security', 'tests']) {
      await page.goto(`${href}?tab=${tab}`)
      await expect(page.getByRole('main')).toBeVisible()
      await shot(`tab-${tab}`)
    }

    await page.goto(`${href}/arch`)
    await expect(page.locator('[data-testid="mermaid-diagram"] svg').first()).toBeVisible({ timeout: 30_000 })
    await shot('architecture')

    await page.goto(`${href}/search`)
    await expect(page.getByRole('heading', { name: 'Code Search' })).toBeVisible()
    await shot('search')

    await page.goto(`${href}/impact`)
    await expect(page.getByRole('heading', { name: 'Change Impact Analysis' })).toBeVisible()
    await shot('impact')

    await page.goto('/settings/ai')
    await expect(page.getByText(/AI Insights:/)).toBeVisible()
    await shot('ai-settings')
  })
}
