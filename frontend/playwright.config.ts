import { defineConfig } from '@playwright/test'

const deploymentURL = process.env.VOICEGUARD_E2E_URL
const baseURL = deploymentURL || 'http://127.0.0.1:5175'

export default defineConfig({
  testDir: './e2e',
  workers: 1,
  timeout: 90_000,
  reporter: 'line',
  use: {
    baseURL,
    channel: process.env.VOICEGUARD_BROWSER_CHANNEL,
    viewport: { width: 1440, height: 1000 },
    actionTimeout: 8000,
    screenshot: 'only-on-failure',
  },
  webServer: deploymentURL ? undefined : {
    command: 'npm run dev -- --host 127.0.0.1 --port 5175 --strictPort',
    url: baseURL,
    reuseExistingServer: false,
  },
})
