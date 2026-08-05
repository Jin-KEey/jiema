import { fileURLToPath, URL } from "node:url";

import vue from "@vitejs/plugin-vue";
import { loadEnv } from "vite";
import { configDefaults, defineConfig } from "vitest/config";

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), "VITE_");
  const backendTarget = env.VITE_BACKEND_TARGET || "http://127.0.0.1:8080";

  return {
    plugins: [vue()],
    resolve: {
      alias: {
        "@": fileURLToPath(new URL("./src", import.meta.url)),
      },
    },
    server: {
      host: "127.0.0.1",
      port: 5173,
      proxy: {
        "^/api(?:/|$)": {
          target: backendTarget,
          changeOrigin: true,
        },
        "^/admin-api(?:/|$)": {
          target: backendTarget,
          changeOrigin: true,
        },
        "^/actuator(?:/|$)": {
          target: backendTarget,
          changeOrigin: true,
        },
      },
    },
    preview: {
      host: "127.0.0.1",
      port: 4173,
    },
    test: {
      environment: "jsdom",
      setupFiles: ["./src/tests/setup.ts"],
      exclude: [...configDefaults.exclude, "e2e/**"],
      clearMocks: true,
      restoreMocks: true,
    },
  };
});
