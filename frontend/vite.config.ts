import { fileURLToPath } from 'node:url'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd())
  const proxy = { '/api': env.VITE_BACKEND_TARGET || 'http://127.0.0.1:8080' }
  return {
    plugins: [react(), tailwindcss()],
    server: {
      proxy,
      fs: {
        allow: ['.', '../benchmarks', '../data'].map(path => fileURLToPath(new URL(path, import.meta.url))),
      },
    },
    preview: { proxy },
  }
})
