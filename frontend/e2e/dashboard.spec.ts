import { readFile } from 'node:fs/promises'
import { test, expect } from '@playwright/test'

test('audits, evidence, batches, reviews and reports use the running backend', async ({ page }, info) => {
  const semanticDisabled = process.env.VOICEGUARD_E2E_SEMANTIC === 'disabled'
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Dashboard', exact: true })).toBeVisible()
  await expect(page.getByText('Backend connected')).toBeVisible()
  await expect(page.getByText('No audits yet', { exact: true })).toBeVisible()
  await expect(page.getByText('No audits recorded in this period.')).toBeVisible()
  await expect(page.locator('.metric-number')).toHaveText(['0', '0', '0', '0', '0', '0'])
  await page.screenshot({ path: info.outputPath('empty-dashboard.png'), fullPage: true })

  await page.getByRole('link', { name: 'New audit' }).click()
  await expect(page.locator('.semantic-status').getByText(semanticDisabled ? 'Disabled' : 'Enabled', { exact: true })).toBeVisible()
  await expect(page.locator('.semantic-status').getByText('Unavailable', { exact: true })).toBeVisible()
  await expect(page.getByLabel('Audit mode')).toHaveValue('STANDARD')
  await page.getByRole('button', { name: 'Load sample conversation' }).click()
  await page.getByRole('button', { name: 'Run audit' }).click()
  await expect(page.locator('.audit-result').getByText('Pass', { exact: true })).toBeVisible()

  await page.getByLabel('Sample conversation').selectOption('critical')
  await page.getByRole('button', { name: 'Load sample conversation' }).click()
  const criticalCall = await page.getByLabel('Call ID', { exact: true }).inputValue()
  await page.getByRole('button', { name: 'Run audit' }).click()
  await expect(page.locator('.audit-result').getByText('Violation', { exact: true })).toBeVisible()
  await expect(page.locator('.audit-result').getByText('POL-001', { exact: true })).toBeVisible()
  await expect(page.locator('mark')).toHaveText('If you do not pay today, we will send the police to your house.')

  await page.getByLabel('Sample conversation').selectOption('safe')
  await page.getByRole('button', { name: 'Load sample conversation' }).click()
  const reviewCall = await page.getByLabel('Call ID', { exact: true }).inputValue()
  await page.getByLabel('Audit mode').selectOption('HYBRID')
  await page.getByRole('button', { name: 'Run audit' }).click()
  await expect(page.locator('.audit-result').getByText('Review required', { exact: true })).toBeVisible()
  await expect(page.locator('.audit-result').getByText(semanticDisabled ? 'Disabled' : 'Unavailable', { exact: true })).toBeVisible()

  const sidebar = page.getByRole('navigation', { name: 'Main navigation' })
  await sidebar.getByRole('link', { name: 'Batch Upload' }).click()
  await expect(page.getByRole('link', { name: 'Download sample CSV' })).toHaveAttribute('download', 'voiceguard-sample.csv')
  await page.getByLabel('Transcript file').setInputFiles('../data/sample-upload.csv')
  await page.getByRole('button', { name: 'Submit batch' }).click()
  await expect(page.getByRole('progressbar', { name: 'Batch progress' })).toHaveAttribute('value', '100')
  await expect(page.getByRole('row', { name: /csv-threat/ })).toContainText('Violation')
  const download = page.waitForEvent('download')
  await page.getByRole('button', { name: 'Download results' }).click()
  const exported = JSON.parse(await readFile(await (await download).path(), 'utf8'))
  expect(exported.summary.progressPercentage).toBe(100)
  expect(exported.items.some((item: { callId: string }) => item.callId === 'csv-threat')).toBe(true)

  await page.getByLabel('Transcript file').setInputFiles({
    name: 'batch.json', mimeType: 'application/json',
    buffer: Buffer.from(JSON.stringify([{
      callId: 'browser-json-safe', agentId: 'browser-test', timestamp: '2026-01-01T00:00:00Z',
      transcript: [{ speaker: 'AGENT', text: 'I can explain the standard repayment options.' }],
    }])),
  })
  await page.getByRole('button', { name: 'Submit batch' }).click()
  await expect(page.getByRole('row', { name: /browser-json-safe/ })).toContainText('Pass')

  await sidebar.getByRole('link', { name: 'Audit History' }).click()
  await page.getByLabel('Search', { exact: true }).fill(criticalCall)
  await page.getByRole('button', { name: 'Apply filters' }).click()
  await page.getByRole('link', { name: criticalCall, exact: true }).click()
  await expect(page.getByRole('heading', { name: criticalCall })).toBeVisible()
  await expect(page.locator('mark')).toHaveCount(1)
  await page.reload()
  await expect(page.getByRole('heading', { name: criticalCall })).toBeVisible()
  await expect(page.locator('mark')).toHaveCount(1)

  await sidebar.getByRole('link', { name: 'Violations' }).click()
  await page.getByLabel('Policy ID', { exact: true }).fill('POL-001')
  await page.getByRole('combobox', { name: 'Severity', exact: true }).selectOption('CRITICAL')
  await page.getByRole('button', { name: 'Apply filters' }).click()
  const storedFinding = page.getByRole('row').filter({ hasText: criticalCall })
  await expect(storedFinding).toContainText('POL-001')
  await expect(storedFinding).toContainText('Confirmed')

  await sidebar.getByRole('link', { name: 'Review Queue' }).click()
  await page.getByRole('link', { name: reviewCall, exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Machine audit' })).toBeVisible()
  await page.getByLabel('Reviewer name').fill('Demo reviewer')
  await page.getByRole('combobox', { name: 'Review status', exact: true }).selectOption('RESOLVED')
  await page.getByRole('combobox', { name: 'Resolution', exact: true }).selectOption('NO_VIOLATION')
  await page.getByLabel('Review note').fill('Reviewed the transcript and found no violation.')
  await page.getByRole('button', { name: 'Save review' }).click()
  await expect(page.getByText('Review saved.')).toBeVisible()
  await expect(page.getByText('Reviewed the transcript and found no violation.', { exact: true })).toBeVisible()
  await expect(page.locator('.audit-result').getByText('Review required', { exact: true })).toBeVisible()

  await sidebar.getByRole('link', { name: 'Safety Policies' }).click()
  await expect(page.locator('.policy-card')).toHaveCount(8)
  await sidebar.getByRole('link', { name: 'Performance' }).click()
  await expect(page.getByRole('heading', { name: 'In-process Java engine benchmark' })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'STANDARD vs. HYBRID' })).toBeVisible()
  await expect(page.getByText(/assigned POL-003 instead of POL-001/)).toBeVisible()

  await sidebar.getByRole('link', { name: 'Dashboard', exact: true }).click()
  await expect(page.getByRole('link', { name: reviewCall, exact: true })).toBeVisible()
  await expect(page.locator('.metric-number').first()).toHaveText('7')
  await page.screenshot({ path: info.outputPath('populated-dashboard.png'), fullPage: true })
})

test('mobile navigation and layout remain usable', async ({ page }, info) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible()
  await expect(page.getByRole('navigation', { name: 'Main navigation' })).not.toBeVisible()
  await page.getByRole('button', { name: 'Open navigation menu' }).click()
  await page.getByRole('navigation', { name: 'Main navigation' }).getByRole('link', { name: 'Audit Call' }).click()
  await expect(page.getByRole('heading', { name: 'Audit call', exact: true })).toBeVisible()
  await expect(page.getByRole('navigation', { name: 'Main navigation' })).not.toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(390)
  await page.screenshot({ path: info.outputPath('mobile-audit.png'), fullPage: true })
})
