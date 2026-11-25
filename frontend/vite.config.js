import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import { VitePWA } from 'vite-plugin-pwa'

// /api 요청은 Spring Boot(8080)로 넘긴다.
// host: true → 같은 Wi-Fi의 휴대폰에서 http://PC-IP:5173 으로 열 수 있다.
// 휴대폰에서 보낸 요청은 Origin이 http://PC-IP:5173 이라 백엔드 CORS에 막히므로,
// 같은 출처로 넘기는 프록시에서는 Origin 헤더를 뗀다(개발 서버 전용).
// PWA: 크롬에서 "앱 설치"가 되도록 서비스 워커를 만든다(배포 빌드에서만, 개발 서버에서는 꺼짐).
// - 화면 파일(js·css·아이콘)만 저장하고, /api 응답(빈자리·시각)은 절대 저장하지 않는다.
// - 새 버전을 올리면 다음에 앱을 열 때 저절로 바뀐다(autoUpdate).
// - manifest는 public/manifest.webmanifest를 그대로 쓴다.
export default defineConfig({
  plugins: [
    react(),
    VitePWA({
      registerType: 'autoUpdate',
      injectRegister: 'script-defer',
      manifest: false,
      workbox: {
        globPatterns: ['**/*.{js,css,html,png,svg,ico,webmanifest}'],
        navigateFallback: '/index.html',
        navigateFallbackDenylist: [/^\/api\//],
        cleanupOutdatedCaches: true,
        clientsClaim: true,
        skipWaiting: true,
        runtimeCaching: [],
        importScripts: ['push-sw.js'], // 웹 푸시 받기(public/push-sw.js)
      },
    }),
  ],
  server: {
    host: true,
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        configure: (proxy) => proxy.on('proxyReq', (req) => req.removeHeader('origin')),
      },
    },
  },
})
