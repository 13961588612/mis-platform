import { defineConfig } from 'vitest/config';
import { loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import { fileURLToPath, URL } from 'node:url';

/** 本地 / preview：/embed/{hostId}/chat 落到 embed.html（生产由 nginx rewrite）。 */
function embedDevFallback() {
  const rewrite = (req: { url?: string }) => {
    const raw = req.url ?? '';
    const path = raw.split('?')[0] ?? '';
    if (path === '/embed' || path.startsWith('/embed/')) {
      const query = raw.includes('?') ? raw.slice(raw.indexOf('?')) : '';
      req.url = `/embed.html${query}`;
    }
  };
  return {
    name: 'embed-dev-fallback',
    configureServer(server: { middlewares: { use: (fn: (req: { url?: string }, res: unknown, next: () => void) => void) => void } }) {
      server.middlewares.use((req, _res, next) => {
        rewrite(req);
        next();
      });
    },
    configurePreviewServer(server: { middlewares: { use: (fn: (req: { url?: string }, res: unknown, next: () => void) => void) => void } }) {
      server.middlewares.use((req, _res, next) => {
        rewrite(req);
        next();
      });
    },
  };
}

export default defineConfig(({ mode }) => {
  // .env.[mode] 中的 VITE_BASE_PATH（生产 /mis/）；dev 默认 /
  const env = loadEnv(mode, process.cwd(), '');
  const base = env.VITE_BASE_PATH || '/';

  return {
    base,
    plugins: [react(), embedDevFallback()],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    server: {
      host: true, // 同时监听 0.0.0.0 / ::，避免仅 [::1] 时 127.0.0.1 无响应
      port: 5174,
      proxy: {
        // chat-core：SSE/REST 消息走 AI Platform Gateway（:3100），须写在通用 /api 之前。
        // 用 127.0.0.1 避免 Windows 上 localhost→::1 而 Gateway 仅听 IPv4。
        '/api/events': {
          target: 'http://127.0.0.1:3100',
          changeOrigin: true,
        },
        '/api/messages': {
          target: 'http://127.0.0.1:3100',
          changeOrigin: true,
        },
        // 业务 REST → Spring mis-gateway → BFF
        '/api': {
          target: 'http://127.0.0.1:8080',
          changeOrigin: true,
        },
        // chat-core 发送通道 /ws/chat → AI Gateway；需 ws:true 升级握手
        '/ws': {
          target: 'http://127.0.0.1:3100',
          changeOrigin: true,
          ws: true,
        },
        // micro-app 子应用（recon）在壳子内发起的 /internal 请求走壳子代理到 recon-service
        '/internal': {
          target: 'http://localhost:8111',
          changeOrigin: true,
        },
      },
    },
    // T07'：Vite 多页 admin/embed 双入口
    // - index.html（管理后台，不静态 import 对话包）
    // - embed.html（嵌入页，只含对话 + A2UI + 事件桥；外部系统 iframe 只拉 embed 包）
    // 生产 nginx：/mis/embed/* → embed.html
    build: {
      rollupOptions: {
        input: {
          main: fileURLToPath(new URL('./index.html', import.meta.url)),
          embed: fileURLToPath(new URL('./embed.html', import.meta.url)),
        },
      },
    },
    test: {
      environment: 'node',
      include: ['src/**/*.{test,spec}.{ts,tsx}'],
    },
  };
});
