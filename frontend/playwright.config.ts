import { defineConfig, devices } from '@playwright/test'

/**
 * Browser tests against a running stack. scripts/ci/check-builder.sh runs them, naming the stack and the account to
 * use, and removes what they create.
 */
export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.e2e.ts',
  // They share one account, which the first of them registers.
  workers: 1,
  forbidOnly: !!process.env.CI,
  reporter: 'list',
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080',
    trace: 'retain-on-failure',
  },
  projects: [{ name: 'chromium', use: devices['Desktop Chrome'] }],
})
