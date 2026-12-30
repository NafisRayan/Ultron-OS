// Modified for new-app: two pages (JARVIS interface and Ultron's screens), product name.
import fs from 'fs';
import os from 'os';
import path from 'path';
import { defineConfig, type Plugin } from 'vitest/config';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';
import { VitePWA } from 'vite-plugin-pwa';

// ultron gui sets the proxy target without exposing an absolute API URL to the
// browser, so requests stay on Vite's origin even on a custom frontend port.
//
// Without that env (a bare `npm run dev`, or a launcher that only spawns Vite)
// Ultron publishes the port it actually bound in ports.json next to its state,
// because 8000 and 5173 are only the first choice: a machine with something else
// on either port moves Ultron, and a proxy pinned to 8000 then answers every
// request with a connection refused that looks exactly like a broken server.
const ultronHome = (): string =>
  process.env.OPENJARVIS_HOME
  || (process.env.XDG_DATA_HOME ? path.join(process.env.XDG_DATA_HOME, 'openjarvis') : path.join(os.homedir(), '.openjarvis'));

const publishedPort = (name: 'api' | 'hud'): number | null => {
  try {
    const ports = JSON.parse(fs.readFileSync(path.join(ultronHome(), 'ports.json'), 'utf8'));
    const port = ports?.[name];
    return typeof port === 'number' && port > 0 && port < 65536 ? port : null;
  } catch {
    // No Ultron state yet (first run, or a plain frontend-only checkout): default.
    return null;
  }
};

const apiPort = publishedPort('api');
const hudPort = publishedPort('hud');
const apiTarget = process.env.OPENJARVIS_VITE_PROXY_TARGET
  || process.env.VITE_API_URL
  || `http://127.0.0.1:${apiPort ?? 8000}`;
const omniTarget = (process.env.OMNIROUTE_URL || 'http://127.0.0.1:20128')
  .replace(/\/v1\/?$/, '')
  .replace(/\/+$/, '');
const omniKey = (process.env.OMNIROUTE_API_KEY || '').trim();

const product = JSON.parse(fs.readFileSync(path.resolve(import.meta.dirname, '../product.json'), 'utf8')) as { name: string; tagline: string };
const named = (text: string) => text.replaceAll('__PRODUCT__', product.name).replaceAll('__TAGLINE__', product.tagline);

/** Puts the name from product.json into the interface. */
const productName = (): Plugin => ({
  name: 'product-name',
  enforce: 'pre',
  transform(code, id) {
    if (/[\\/]src[\\/]jarvis[\\/]/.test(id) && /__(PRODUCT|TAGLINE)__/.test(code)) return { code: named(code), map: null };
  },
  transformIndexHtml: { order: 'pre', handler: named },
});

/** `/ultron` is Ultron's own address for its voice screen: the desktop window and the
 * phone link use it. The Python server does the same (server/app.py). */
const ultronPage = (): Plugin => {
  const rewrite = (req: { url?: string }, _res: unknown, next: () => void) => {
    if (req.url && /^\/ultron\/?(\?|$)/.test(req.url)) req.url = req.url.replace(/^\/ultron\/?/, '/ultron.html');
    next();
  };
  return {
    name: 'ultron-page',
    configureServer: (s) => void s.middlewares.use(rewrite),
    configurePreviewServer: (s) => void s.middlewares.use(rewrite),
  };
};

export default defineConfig({
  define: {
    'import.meta.env.VITE_ULTRON_CLOUD_MODEL': JSON.stringify(
      process.env.ULTRON_CLOUD_MODEL || process.env.OMNIROUTE_MODEL || 'ultron-free',
    ),
  },
  resolve: {
    alias: {
      '@j': path.resolve(import.meta.dirname, './src/jarvis'),
      '@': path.resolve(import.meta.dirname, './src'),
    },
  },
  plugins: [
    productName(),
    ultronPage(),
    react(),
    tailwindcss(),
    VitePWA({
      registerType: 'autoUpdate',
      // This interface moved to /classic. Its old worker would keep answering for /, so it removes itself.
      selfDestroying: true,
      manifest: {
        id: '/',
        name: product.name,
        short_name: product.name,
        description: 'Personal AI assistant',
        theme_color: '#090909',
        background_color: '#090909',
        display: 'standalone',
        start_url: '/',
        scope: '/',
        icons: [
          { src: 'pwa-192x192.png', sizes: '192x192', type: 'image/png' },
          { src: 'pwa-512x512.png', sizes: '512x512', type: 'image/png' },
        ],
      },
      workbox: {
        globPatterns: ['**/*.{js,css,html,ico,png,svg}'],
        navigateFallbackDenylist: [/^\/ultron/, /^\/v1\//, /^\/health/, /^\/dashboard/, /^\/api\//],
      },
    }),
  ],
  build: {
    outDir: '../src/ultron/server/static',
    emptyOutDir: true,
    // Tailwind 4 needs these versions, so older targets would not help.
    target: ['es2022', 'edge111', 'firefox113', 'chrome111', 'safari16.4'],
    rolldownOptions: {
      input: {
        main: path.resolve(import.meta.dirname, 'index.html'),
        ultron: path.resolve(import.meta.dirname, 'ultron.html'),
      },
      output: {
        codeSplitting: {
          groups: [
            { name: 'react', test: /node_modules[\\/](react|react-dom)[\\/]/ },
            {
              name: 'markdown',
              test: /node_modules[\\/](react-markdown|rehype-highlight|remark-gfm)[\\/]/,
            },
            { name: 'router', test: /node_modules[\\/]react-router[\\/]/ },
          ],
        },
      },
    },
  },
  server: {
    host: '127.0.0.1',
    // The same port `ultron gui` published, so the URL the app opens is the one Vite
    // serves. A hard 5173 here would silently serve a second, stale HUD when the
    // published one is elsewhere.
    port: hudPort ?? 5173,
    proxy: {
      // ws: true is required for the /v1/agents/events WebSocket. Without it
      // Vite proxies the HTTP request but not the upgrade, so the socket never
      // opens — no error, no close event, just silence — and every live agent
      // view sits empty in dev while working in a production build.
      '/v1': {
        target: apiTarget,
        changeOrigin: true,
        ws: true,
      },
      '/health': apiTarget,
      '/api': apiTarget,
      // Voice mode talks to the local OmniRoute gateway directly: ~0.3s to
      // first token vs ~4.6s through the agent server's tool-laden prompt.
      '/omni': {
        target: omniTarget,
        changeOrigin: true,
        rewrite: (p) => p.replace(/^\/omni/, ''),
        ...(omniKey ? { headers: { Authorization: `Bearer ${omniKey}` } } : {}),
      },
    },
  },
  test: {
    projects: [
      {
        extends: true,
        test: { name: 'jarvis', include: ['tests/**/*.test.{ts,tsx}'], setupFiles: ['tests/setup-dom.ts'] },
      },
      // Ultron's own tests. Run them only after the security review is approved.
      { extends: true, test: { name: 'ultron', include: ['src/**/*.test.{ts,tsx}'] } },
    ],
  },
});
