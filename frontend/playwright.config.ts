import { defineConfig, devices } from "@playwright/test";

// The e2e backend (8091) uses a scripted chat model and a fresh Testcontainers database, so runs are free and
// start from the demo seed. Needs Docker and JAVA_HOME pointing at JDK 25.
const mvnw = process.platform === "win32" ? String.raw`.\mvnw.cmd` : "./mvnw";

export default defineConfig({
  testDir: "e2e",
  // ponytail: one worker, because the flows share one database (the refund the employee confirms is the one the
  // manager approves). Give each test its own order before running in parallel.
  workers: 1,
  outputDir: "test-results",
  use: { baseURL: "http://localhost:5174", trace: "retain-on-failure" },
  projects: [{ name: "chromium", use: { ...devices["Desktop Chrome"] } }],
  webServer: [
    {
      command: `${mvnw} -q spring-boot:test-run -Dspring-boot.test-run.main-class=dev.saul.agent.E2eApplication`,
      cwd: "../backend",
      url: "http://localhost:8091/actuator/health",
      timeout: 240_000,
      reuseExistingServer: false, // always a fresh database; a reused one already has the refund
    },
    {
      command: "npx vite --port 5174 --strictPort",
      env: { API_URL: "http://localhost:8091" },
      url: "http://localhost:5174",
      reuseExistingServer: !process.env.CI,
    },
  ],
});
