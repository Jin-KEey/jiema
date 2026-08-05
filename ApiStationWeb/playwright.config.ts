import { defineConfig } from "@playwright/test";

const baseURL = "http://127.0.0.1:4173";
const releaseMode = process.env.npm_lifecycle_event === "e2e:release";

export default defineConfig({
  timeout: 60_000,
  testDir: "./e2e/specs",
  expect: { timeout: 6_000 },
  fullyParallel: false,
  workers: 1,
  retries: 0,
  reporter: "list",
  outputDir: "test-results",
  use: {
    baseURL,
    locale: "zh-CN",
    timezoneId: "Asia/Shanghai",
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
    video: "off",
  },
  projects: [
    {
      name: "chrome",
      use: { channel: "chrome", viewport: { width: 1440, height: 900 } },
    },
    {
      name: "edge",
      use: { channel: "msedge", viewport: { width: 1440, height: 900 } },
    },
  ],
  webServer: releaseMode
    ? {
        command:
          "node e2e/same-origin-server.mjs --port 4173 --static-dir dist",
        url: `${baseURL}/api/__e2e/ready`,
        reuseExistingServer: false,
        timeout: 30_000,
      }
    : [
        {
          command:
            "node e2e/same-origin-server.mjs --port 8089 --api-only",
          url: "http://127.0.0.1:8089/api/__e2e/ready",
          reuseExistingServer: false,
          timeout: 30_000,
        },
        {
          command: "node e2e/vite-server.mjs",
          url: baseURL,
          reuseExistingServer: false,
          timeout: 30_000,
        },
      ],
});
