# 달빛거리

대형 행사가 끝난 뒤, 각자 집에 가는 길 위에서 빈자리가 있는 골목 가게를 알려 주는 서비스입니다. 한 가게를 보는 사람 수는 남은 테이블 수만큼으로 묶어서 한곳에 몰리지 않게 합니다.

- `backend/` Spring Boot 4.1 (Java 21), 개발 중에는 H2 파일 DB, 운영은 PostgreSQL 16 (Docker)
- `frontend/` React 19 + Vite, 지도는 Leaflet(OpenStreetMap)

## 실행

필요한 것: JDK 21, Node.js 20 이상

새 터미널을 열어야 JDK 설치로 잡힌 `JAVA_HOME`이 적용됩니다.

```powershell
cd backend
.\gradlew.bat bootRun
```

```powershell
cd frontend
npm install
npm run dev
```

브라우저에서 http://localhost:5173 을 엽니다. `/api` 요청은 Vite가 8080으로 넘깁니다.

DB를 처음 상태로 돌리려면 백엔드를 끄고 `backend/data` 폴더를 지운 뒤 다시 켭니다. 비어 있으면 시연 데이터가 다시 들어갑니다.

### 내 휴대폰에서 열기 (같은 Wi-Fi)

1. PC와 휴대폰을 같은 Wi-Fi에 연결합니다.
2. 위처럼 백엔드와 프론트엔드를 켭니다. 프론트엔드는 네트워크 주소(`Network: http://PC-IP:5173`)도 함께 엽니다.
3. 휴대폰 브라우저에서 `http://PC-IP:5173` 을 엽니다. PC의 IP는 PowerShell에서 `ipconfig` 로 확인합니다.
4. 홈 화면에 추가하면 앱처럼 아이콘으로 열립니다(안드로이드 크롬: 메뉴 → 홈 화면에 추가, 아이폰 사파리: 공유 → 홈 화면에 추가).

Windows 방화벽 창이 뜨면 Node.js를 허용해야 휴대폰에서 접속됩니다. 회사·학교 Wi-Fi는 기기끼리 접속을 막아 두는 경우가 있습니다.

## 시연 주소

| 화면 | 주소 |
|---|---|
| 시민 (휴대폰 크기로 보기) | http://localhost:5173/ |
| 상인 | http://localhost:5173/m/demo-store-1 (숫자는 가게 ID 1~9) |
| 상인(처음부터 시험) | 가게 코드 `test-01` ~ `test-05`: 약관 동의, 사업자 확인, 가게 설정이 안 된 빈 가게 |
| 행정 | http://localhost:5173/admin  계정은 `.env`의 `ADMIN_LOGIN_ID`, `ADMIN_PASSWORD` (없으면 기본 시연 계정) |

개발용 로그인 정보는 `backend/src/main/java/kr/dalbit/geori/service/DemoSeeder.java` 맨 위 주석에 있습니다. 배포 전에 반드시 바꿉니다.

### 시연 순서

1. 시민 화면 첫 화면에는 집 방향과 행사장 주변 식당이 나옵니다. 집 방향(예: 신길)을 정하면 집 가는 길 식당으로 바뀝니다.
2. 행사 중에도 "미리 자리 맡기"를 할 수 있습니다. 가게마다 사장님이 정한 수(기본은 빈 테이블의 절반)까지만 받습니다.
3. 행정 화면에서 재생하거나 "지금 행사 끝남으로 표시"를 누르면, 미리 맡은 손님은 5분 안에 "출발할게요"를 눌러야 합니다. 안 누르면 자리가 풀리고 그 기기는 그날 미리 맡기를 못 합니다.
4. "가게 QR 찍기(시연)"로 방문을 확인하면 리뷰를 남길 수 있습니다(방문 한 건당 한 번).
5. 상인 링크로 처음 들어오면 사업자등록번호·대표자·개업일을 내고, 행정 화면 "참여 가게"에서 승인해야 손님에게 보입니다. `demo-store-4`(대방어집)는 승인 대기 상태로 들어 있습니다.
6. "처음으로"를 누르면 자리 맡기·방문·대기 기록이 지워지고 빈 테이블 수도 처음 값으로 돌아갑니다.

## 시연값과 실제 데이터

- 집 방향 역: 시연용 12개 역에 더해, 서버가 뜰 때 서울시 지하철역 정보(`subwayStationMaster`)로 서울 안 지하철역을 모두 넣습니다(`StationCatalogSync`). 막차는 서울시 역 시간표(`SearchSTNTimeTableByIDService`)로 계산합니다(`LastTrainService`): 노선망에서 찾은 길을 뒤에서부터 거꾸로, 같은 열차번호가 내릴 역에 실제로 닿는 가장 늦은 열차를 고르고 갈아타는 역에서는 4분 여유를 둡니다. 행사 날 요일(평일·토·휴일) 시간표를 쓰고, 받은 시간표는 `data/timetable/`에 일주일 동안 저장합니다. 시간표가 없는 경전철 등만 어림값이며 화면에 "막차 (어림)"으로 표시합니다.
- 실제 분석 값: 역별 승차 배수(5호선 여의도 2.9배 등), 달빛야장 후보 5곳의 매출·밤 9시 이후 비중·밤 인구
- 시연값: 막차 시각, 탑승 시간, 가게(이름은 가상), 동선 두 가지(ODsay 연결 전 계산)
- 아직 연결 안 함: 서울 실시간 도시데이터(종료 자동 감지), 막차 API, ODsay, 웹 푸시. 지금은 화면이 몇 초마다 다시 물어보는 방식입니다.

## 배포 및 CI/CD

운영 환경은 **Ubuntu 미니PC (Docker: Spring Boot + PostgreSQL 16, DuckDNS + Caddy HTTPS)** 백엔드(`https://dalbit.ser5tack.duckdns.org`)와 **Vercel (화면, PWA)** 프론트엔드(`https://dalbit-geori.vercel.app`)로 구성되어 있습니다. 자세한 배포·운영 순서는 [DEPLOY.md](DEPLOY.md)에 있습니다.

- **CI (GitHub Actions, `.github/workflows/ci.yml`)**: `main` push 및 PR마다 백엔드 단위 테스트·JAR 빌드, 프론트엔드 린트·빌드, H2 인메모리 E2E, **PostgreSQL 16 + `prod` 프로파일 통합 테스트**, **Docker 이미지 빌드 검증**, **CD 스크립트 검증**을 수행합니다.
- **CD (Ubuntu 미니PC Pull 기반 자동 배포, `deploy/minipc/`)**: Public 저장소 보안을 위해 Self-hosted Runner나 외부 SSH 키를 쓰지 않고, 미니PC의 `systemd timer`(`dalbit-deploy.timer`)가 2분마다 GitHub REST API로 `main` 최신 커밋의 CI 통과 여부를 확인해 백엔드 변경 시에만 Docker 이미지를 빌드·교체합니다. Health Check 실패 시 직전 정상 이미지로 자동 롤백하며, PostgreSQL 컨테이너와 `.env`·`compose.yaml`은 보존됩니다. 자세한 설치·운영 방법은 [deploy/minipc/README.md](deploy/minipc/README.md)를 참고하세요.
- 프론트엔드는 상대 경로(`/api/v1/...`)로 요청하며, `frontend/vercel.json`의 Rewrite를 통해 신규 미니PC 백엔드로 전달됩니다. `main`에 push하면 Vercel이 자동으로 다시 배포됩니다.
- 백엔드 이미지는 `backend/Dockerfile`을 사용하며, 서울시 역 정보·막차 시간표는 `backend/seed/`에 받아 둔 파일을 함께 넣습니다(기존 Render 백업 설정은 `render.yaml`, AWS EC2 스크립트는 `deploy/`).
- 배포 서버(`application-prod.properties`)에서는 H2 콘솔이 꺼지고, 시연용 사장님 링크(`demo-store-*`, `test-0*`)는 운영 환경변수의 `DEMO_LINKS=true`일 때만 열립니다.

정식 운영 전에 더 할 것: 시연 데이터 끄기(`SEED_DEMO=false`), 시연 상인 링크 끄기(`DEMO_LINKS=false`), `DDL_AUTO=validate` 전환, 관리자 비밀번호 10자 이상 강화, 개인정보 처리방침 법률 검토.
