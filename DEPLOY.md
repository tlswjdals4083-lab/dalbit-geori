# 배포 안내 (Ubuntu 미니PC Docker + Vercel)

화면(프론트엔드 PWA)은 **Vercel**, 백엔드(Spring Boot + PostgreSQL 16)는 **Ubuntu 미니PC Docker 환경**에 올리고 **DuckDNS + Caddy**로 HTTPS를 연결해 운영합니다.

- **프론트엔드 (Vercel)**: `https://dalbit-geori.vercel.app` (보조: `https://encore-alley.vercel.app`)
- **백엔드 (Ubuntu 미니PC)**: `https://dalbit.ser5tack.duckdns.org`
- **API Base URL**: `https://dalbit.ser5tack.duckdns.org/api/v1`

```text
휴대폰/브라우저 ──HTTPS──▶ Vercel (React 19 PWA) ──/api rewrite──▶ Ubuntu 미니PC (Caddy HTTPS → Spring Boot Docker + PostgreSQL 16)
```

---

## 1. 운영 환경 구성 요약

### 백엔드 (Ubuntu 미니PC)
- **런타임**: Docker (`backend/Dockerfile`, Java 21 / Spring Boot 4.1.3)
- **데이터베이스**: PostgreSQL 16 (Docker 볼륨으로 영구 저장, `DATABASE_URL` 또는 `DB_URL`/`DB_USER`/`DB_PASSWORD` 사용)
- **도메인·HTTPS**: DuckDNS(`dalbit.ser5tack.duckdns.org`) + Caddy 자동 HTTPS 리버스 프록시 → 백엔드 `8080`
- **시드 데이터**: `backend/seed/`(서울시 공개 지하철역 정보·막차 시간표)가 이미지에 포함됩니다.

### 프론트엔드 (Vercel)
- **Root Directory**: `frontend`
- **API 연동**: 프론트엔드 코드는 상대 경로(`/api/v1/...`)만 호출하며, `frontend/vercel.json`의 Rewrite 규칙이 `/api/:path*` 요청을 `https://dalbit.ser5tack.duckdns.org/api/:path*`로 전달합니다.
- **PWA 캐시**: `frontend/vite.config.js`에서 `runtimeCaching: []`과 `navigateFallbackDenylist: [/^\/api\//]`를 적용해 API 응답은 캐시하지 않으며, `frontend/vercel.json`에서 `/sw.js`와 `/index.html`에 `no-cache` 헤더를 내려 배포 시 즉시 최신 화면이 반영됩니다.

---

## 2. 필수 환경변수 (미니PC 서버에만 보관)

`.env` 및 `.env.production`은 `.gitignore`에 포함되어 있으며 **절대 GitHub에 올리지 않습니다.**

| 이름 | 설명 |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `SERVER_ADDRESS` | `0.0.0.0` (Docker 컨테이너 외부 수신용) |
| `CORS_ORIGIN` | `https://dalbit-geori.vercel.app,https://encore-alley.vercel.app` (Vercel 주소가 빠지면 `POST` 요청이 `403 Invalid CORS request`) |
| `DATABASE_URL` | PostgreSQL 16 연결 문자열 (`postgresql://사용자:비밀번호@호스트:5432/DB`) |
| `SEOUL_API_KEY` | 서울 열린데이터광장 인증키 |
| `TMAP_APP_KEY` | (선택) T map 보행자 경로 키 |
| `ADMIN_LOGIN_ID` | 행정 아이디 |
| `ADMIN_PASSWORD` | **10자 이상, 개발용과 다른 비밀번호 권장** |
| `ADMIN_NAME` | (선택) 행정 화면 표시 이름 |
| `SEED_DEMO` | 시연 행사·가게 초기 적재 여부 (`true` / 실운영 시 `false`) |
| `DEMO_LINKS` | 시연용 상인 링크(`demo-store-*`, `test-0*`) 허용 여부 (시연 종료 후 `false`) |

---

## 3. 배포 및 업데이트 순서

### 프론트엔드 (Vercel)
- GitHub `main` 브랜치에 push/병합하면 Vercel이 자동으로 다시 빌드·배포합니다(1분 내 반영).
- 백엔드 주소가 바뀌면 `frontend/vercel.json`의 `/api/:path*` `destination`을 수정해 push합니다.

### 백엔드 (Ubuntu 미니PC)
1. 미니PC에서 최신 코드 받기:
   ```bash
   git pull origin main
   ```
2. Docker 이미지 재빌드 및 재기동:
   ```bash
   docker compose up -d --build
   ```
3. 헬스체크:
   ```bash
   curl -i https://dalbit.ser5tack.duckdns.org/api/v1/events/current
   ```

---

## 4. 배포 후 확인 체크리스트

- [ ] `https://dalbit.ser5tack.duckdns.org/api/v1/events/current` → `200 OK` JSON 응답
- [ ] `https://dalbit.ser5tack.duckdns.org/h2-console` → `404` (`prod` 프로파일에서 H2 콘솔 꺼짐)
- [ ] `https://dalbit-geori.vercel.app` 접속 시 시민 화면, 행사 목록, 식당 목록 정상 조회
- [ ] Vercel 화면에서 `POST` 요청 및 `https://dalbit-geori.vercel.app/admin` 로그인 시 CORS 오류 없음
- [ ] 시연 종료 후 미니PC 환경변수에서 `DEMO_LINKS=false`로 변경

---

## 5. 배포 서버에서 달라지는 점 (`application-prod.properties`)

- DB 웹 콘솔(`spring.h2.console.enabled`) 꺼짐
- `server.forward-headers-strategy=framework` 적용(Caddy/프록시 뒤의 실제 클라이언트 IP 기준 Rate Limit 동작)
- 시연용 사장님 링크(`demo-store-N`, `test-01~05`)는 `DEMO_LINKS=true`일 때만 열림

---

## 6. 참고: 기타 배포 설정 (백업·이전용)

- **Render (기존 무료 웹 서비스)**: 저장소 루트의 `render.yaml`이 남아 있습니다. 신규 미니PC 서버 연동이 완전히 검증되기 전까지는 기존 Render 서비스를 유지하며, 검증 완료 후 종료합니다.
- **AWS EC2**: `deploy/ec2-setup.sh`(Ubuntu 24.04 초기 설치)와 `deploy/deploy.ps1`(PC에서 한 줄 배포)이 준비되어 있습니다.
