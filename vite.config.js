import { fileURLToPath } from "node:url";
import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

const words = f => fileURLToPath(new URL(`./src/words/${f}.js`, import.meta.url));
export default defineConfig({
  // every element goes through src/words, so all pages can be shown in Tamil
  plugins: [react({ jsxImportSource: "maatram-words" })],
  resolve: { alias: { "maatram-words/jsx-runtime": words("jsx-runtime"), "maatram-words/jsx-dev-runtime": words("jsx-dev-runtime") } },
  server: {
    proxy: {
      "/api": process.env.API_TARGET || "http://127.0.0.1:8080"
    }
  }
});
