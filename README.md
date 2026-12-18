# 달빛거리

대형 행사가 끝난 뒤, 각자 집에 가는 길 위에서 빈자리가 있는 골목 가게를 알려 주는 서비스입니다. 한 가게를 최근에 본 사람이 남은 테이블의 3배를 넘으면 그 가게를 목록 뒤로 보내서 한곳에 몰리지 않게 합니다.

- `backend/` Spring Boot 4.1 (Java 21), 개발 중에는 H2 파일 DB, 운영은 PostgreSQL 16 (Docker)
- `frontend/` React 19 + Vite, 지도는 Leaflet(OpenStreetMap)

## 바로 써 보기

https://dalbit-geori.vercel.app 을 휴대폰이나 PC 브라우저에서 엽니다. 서버가 인터넷에 있어서 같은 Wi-Fi가 아니어도 되고, LTE·5G로도 열립니다.

홈 화면에 추가하면 앱처럼 아이콘으로 열립니다(안드로이드 크롬: 메뉴 → 홈 화면에 추가, 아이폰 사파리: 공유 → 홈 화면에 추가).

## 내 PC에서 실행 (개발용)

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

위 두 명령을 모두 켜 둔 PC에서만 `http://localhost:5173` 이 열립니다. 켜지 않았으면 빈 화면이 나오니, 그냥 써 보려면 위의 배포된 사이트를 엽니다. `/api` 요청은 Vite가 8080으로 넘깁니다.

DB를 처음 상태로 돌리려면 백엔드를 끄고 `backend/data` 폴더를 지운 뒤 다시 켭니다. 비어 있으면 시연 데이터가 다시 들어갑니다.

### 개발 중인 화면을 휴대폰에서 확인하기

배포된 사이트를 볼 때는 필요 없습니다. 아직 배포하지 않은 화면을 내 PC에서 켜고 휴대폰으로 볼 때만 PC와 휴대폰이 같은 Wi-Fi에 있어야 합니다.

1. 위처럼 백엔드와 프론트엔드를 켭니다.
2. 휴대폰 브라우저에서 `http://PC-IP:5173` 을 엽니다. PC의 IP는 PowerShell에서 `ipconfig` 로 확인합니다.

Windows 방화벽 창이 뜨면 Node.js를 허용해야 합니다. 회사·학교 Wi-Fi는 기기끼리 접속을 막아 두는 경우가 있습니다.

## 시연 주소

PC와 휴대폰 모두 아래 주소로 바로 열립니다.

| 화면 | 주소 |
|---|---|
| 손님 | https://dalbit-geori.vercel.app/ |
| 사장님 | https://dalbit-geori.vercel.app/m/demo-store-1 |
| 행정(로그인 없이 보기만) | https://dalbit-geori.vercel.app/admin |

- 사장님 주소의 숫자는 가게 ID입니다. "사장님으로 시작"의 "시연용 가게로 들어가기"에서 종로포차처럼 이름으로 골라도 됩니다. 가게 등록부터 해 보려면 "사장님으로 시작"에서 가게 코드 `test-01` ~ `test-05`를 넣습니다(약관 동의, 사업자 확인, 가게 설정이 안 된 빈 가게).
- 행정 화면은 로그인하지 않으면 집계만 보입니다. 가게 승인, 행사 종료, 내려받기, 사업자 정보 확인은 담당자 로그인이 필요합니다. 개발용 계정은 `.env`의 `ADMIN_LOGIN_ID`, `ADMIN_PASSWORD`로 정합니다.
- 시연용 사장님 주소와 행정 둘러보기는 서버 설정이 `DEMO_LINKS=true`일 때만 열립니다.

### 시연 순서

1. 시민 화면 첫 화면에는 집 방향과 행사장 주변 식당이 나옵니다. 집 방향(예: 신길)을 정하면 집 가는 길 식당으로 바뀝니다.
2. 행사 전에는 다가오는 행사에서 "미리 예약하기"를 눌러 가게를 앱에서 바로 예약합니다. 사장님은 "예약 관리" 탭에서 행사마다 받을 팀 수를 정하고 들어온 예약을 봅니다. 행사 날에는 예약한 만큼 빈 테이블에서 빼 두고, 예약 시각에서 20분이 지나면 풉니다.
3. 행사 중에도 "미리 자리 맡기"를 할 수 있습니다. 가게마다 사장님이 정한 수(기본은 빈 테이블의 절반)까지만 받습니다.
4. 행정 화면에 로그인해 재생하거나 "지금 행사 끝남으로 표시"를 누르면, 미리 맡은 손님은 5분 안에 "가게로 출발할게요"를 눌러야 합니다. 안 누르면 자리가 풀리고 그 기기는 그날 미리 맡기를 못 합니다.
5. "가게 QR 찍기"로 방문을 확인하면 리뷰를 남길 수 있습니다(방문 한 건당 한 번).
6. 상인 링크로 처음 들어오면 사업자등록번호·대표자·개업일을 내고, 행정 화면 "참여 가게"에서 승인해야 손님에게 보입니다. `demo-store-4`(대방어집)는 승인 대기 상태로 들어 있습니다.
7. "처음으로"를 누르면 자리 맡기·방문·대기 기록이 지워지고 빈 테이블 수도 처음 값으로 돌아갑니다.

## 시연값과 실제 데이터

- 집 방향 역: 시연용 12개 역에 더해, 서버가 뜰 때 서울시 지하철역 정보(`subwayStationMaster`)로 서울 안 지하철역을 모두 넣습니다(`StationCatalogSync`). 막차는 서울시 역 시간표(`SearchSTNTimeTableByIDService`)로 계산합니다(`LastTrainService`): 노선망에서 찾은 길을 뒤에서부터 거꾸로, 같은 열차번호가 내릴 역에 실제로 닿는 가장 늦은 열차를 고르고 갈아타는 역에서는 4분 여유를 둡니다. 행사 날 요일(평일·토·휴일) 시간표를 쓰고, 받은 시간표는 `data/timetable/`에 일주일 동안 저장합니다. 시간표가 없는 경전철 등만 어림값이며 화면에 "막차 (어림)"으로 표시합니다.
- 실제 분석 값: 역별 승차 배수(5호선 여의도 2.9배 등), 달빛야장 후보 5곳의 매출·밤 9시 이후 비중·밤 인구
- 시연값: 가게(이름은 가상)와 빈 테이블 수, 서울사랑상품권을 받는지 표시(결제는 앱이 아니라 가게에서 함), 시연 행사의 시각과 역별 예상 인파
- 연결된 것: 서울 실시간 도시데이터(혼잡도·날씨·상권 결제, 행사 종료 감지), 서울시 문화행사 정보, 일반음식점 인허가 대조, 지하철 역 시간표(막차), 웹 푸시 알림, 걷는 길 경로(T map 또는 OpenStreetMap)
- 행사 종료 감지는 검증 중입니다. 감지 시각을 기록만 하고, 실제 종료 처리는 담당자가 행정 화면에서 합니다.
- 화면은 몇 초마다 서버에 다시 물어 새로 고칩니다.

### 미리 받아 둔 데이터의 출처와 수집 기간

아래는 모두 서울 열린데이터광장(data.seoul.go.kr) 자료입니다.

| 데이터 | 자료 기준 기간 | 수집한 날 | 쓰는 곳 |
|---|---|---|---|
| 지하철 역별 열차 시간표(`SearchSTNTimeTableByIDService`) | 토요일 시간표 | 2026.11.25 | 막차 계산, `backend/seed/timetable/` |
| 역사마스터(`subwayStationMaster`), 노선별 역 정보(`SearchSTNBySubwayLineInfo`) | 수집일 현재 | 2026.11.25 | 역 위치와 경로, `backend/seed/seoul/` |
| 역별 시간대별 승하차 인원(`CardSubwayTime`) | 2026년 8월 | 2026.11.28 | 역 대기 어림, `backend/seed/seoul/subway_hourly.json` |
| 역별 일별 승하차 인원(`CardSubwayStatsNew`) | 2026.9.5(불꽃축제)와 비교한 토요일 8.22, 8.29, 9.12, 9.19 | 2026.11.25 이전 | 역별 승차 배수(여의도 2.9배 등) |
| 상권분석서비스 추정매출, 행정동(OA-22175) | 2025년 3분기 | 2026.11.25 이전 | 달빛야장 후보지 |
| 행정동 단위 서울 생활인구(OA-14991) | 2025년 9월 | 2026.11.25 이전 | 달빛야장 후보지의 밤 인구 |
| 실시간 도시데이터(OA-21285), 잠실 공연 시험 기록 | 2026.12.5 17:00~21:49 | 2026.12.5 | 행사 종료 감지 규칙 검증 |

실시간 도시데이터, 문화행사 정보, 일반음식점 인허가, 다른 요일의 시간표는 미리 받아 두지 않고 서버가 실행 중에 받아 옵니다.

## 배포 및 CI/CD

운영 환경은 **Ubuntu 미니PC (Docker: Spring Boot + PostgreSQL 16, DuckDNS + Caddy HTTPS)** 백엔드(`https://dalbit.ser5tack.duckdns.org`)와 **Vercel (화면, PWA)** 프론트엔드(`https://dalbit-geori.vercel.app`)로 구성되어 있습니다. 자세한 배포·운영 순서는 [DEPLOY.md](DEPLOY.md)에 있습니다.

- **CI (GitHub Actions, `.github/workflows/ci.yml`)**: `main` push 및 PR마다 백엔드 단위 테스트·JAR 빌드, 프론트엔드 린트·빌드, H2 인메모리 E2E, **PostgreSQL 16 + `prod` 프로파일 통합 테스트**, **Docker 이미지 빌드 검증**, **CD 스크립트 검증**을 수행합니다.
- **CD (Ubuntu 미니PC Pull 기반 자동 배포, `deploy/minipc/`)**: Public 저장소 보안을 위해 Self-hosted Runner나 외부 SSH 키를 쓰지 않고, 미니PC의 `systemd timer`(`dalbit-deploy.timer`)가 2분마다 GitHub REST API로 `main` 최신 커밋의 CI 통과 여부를 확인해 백엔드 변경 시에만 Docker 이미지를 빌드·교체합니다. Health Check 실패 시 직전 정상 이미지로 자동 롤백하며, PostgreSQL 컨테이너와 `.env`·`compose.yaml`은 보존됩니다. 자세한 설치·운영 방법은 [deploy/minipc/README.md](deploy/minipc/README.md)를 참고하세요.
- 프론트엔드는 상대 경로(`/api/v1/...`)로 요청하며, `frontend/vercel.json`의 Rewrite를 통해 신규 미니PC 백엔드로 전달됩니다. `main`에 push하면 Vercel이 자동으로 다시 배포됩니다.
- 백엔드 이미지는 `backend/Dockerfile`을 사용하며, 서울시 역 정보·막차 시간표는 `backend/seed/`에 받아 둔 파일을 함께 넣습니다(기존 Render 백업 설정은 `render.yaml`, AWS EC2 스크립트는 `deploy/`).
- 배포 서버(`application-prod.properties`)에서는 H2 콘솔이 꺼지고, 시연용 사장님 링크(`demo-store-*`, `test-0*`)는 운영 환경변수의 `DEMO_LINKS=true`일 때만 열립니다.

정식 운영 전에 더 할 것: 시연 데이터 끄기(`SEED_DEMO=false`), 시연 상인 링크 끄기(`DEMO_LINKS=false`), `DDL_AUTO=validate` 전환, 관리자 비밀번호 10자 이상 강화, 개인정보 처리방침 법률 검토.
