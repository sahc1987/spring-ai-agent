import tailwindcss from "@tailwindcss/vite";
import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

// Playwright points this at the e2e backend (8091); the dev backend is 8090.
const api = process.env.API_URL ?? "http://localhost:8090";

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    // Same origin as the API, so the session cookie and CSRF work without CORS.
    proxy: { "/api": api, "/actuator": api },
  },
  test: {
    include: ["src/**/*.test.{ts,tsx}"], // e2e/ belongs to Playwright
    environment: "jsdom",
    globals: true,
    setupFiles: ["src/test-setup.ts"],
  },
});
