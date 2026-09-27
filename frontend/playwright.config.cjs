const { defineConfig, devices } = require('@playwright/test');

module.exports = defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 2 : 0,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: 'http://127.0.0.1:3002',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'retain-on-failure',
    launchOptions: {
      args: ['--disable-dev-shm-usage']
    }
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] }
    }
  ],
  webServer: [
    {
      command: 'node ../tests/web-agent-server.mjs',
      url: 'http://127.0.0.1:3010/health',
      reuseExistingServer: true,
      timeout: 120000
    },
    {
      command: 'npm run start',
      url: 'http://127.0.0.1:3002',
      reuseExistingServer: true,
      timeout: 120000
    }
  ]
});
