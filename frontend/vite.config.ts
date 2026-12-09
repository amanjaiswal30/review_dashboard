import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// `npm run dev` proxies /api to the Spring app; `npm run build` writes into the app's static folder
// so one JAR serves both API and UI.
export default defineConfig({
  plugins: [react()],
  server: { proxy: { "/api": "http://localhost:8080" } },
  build: { outDir: "../app/src/main/resources/static", emptyOutDir: true },
});
