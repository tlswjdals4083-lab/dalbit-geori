# 배포 안내 (Render + Vercel, 무료·카드 없이)

화면은 Vercel(`https://<프로젝트>.vercel.app`), 서버는 Render 무료 웹 서비스(`https://encore-alley.onrender.com`, 옛 이름을 그대로 쓰는 서버 주소)에 올립니다.
둘 다 GitHub 계정으로 가입하고 카드가 필요 없습니다. 휴대폰은 Vercel 주소 하나만 엽니다.

```
휴대폰 ──https──▶ Vercel (화면, PWA) ──/api──▶ Render (Spring Boot, Docker)
```

## 무료 플랜에서 알아 둘 것

- **15분 동안 아무 요청이 없으면 서버가 잠듭니다.** 다음 요청 때 깨어나는 데 1분쯤 걸립니다.
  - 시연 10분 전에 앱을 한 번 열어 두거나, 아래 "잠들지 않게 하기"를 설정합니다.
- **서버가 다시 켜질 때마다 데이터가 처음 상태로 돌아갑니다**(디스크가 유지되지 않음). 시연 행사·가게는 매번 새로 들어가므로 시연에는 지장이 없지만, 그날 쌓인 자리·리뷰는 사라집니다.
- 서버는 싱가포르에 있습니다. 서울시 API가 해외에서 막히더라도 역 정보와 막차 시간표는 이미 받아 둔 파일(`backend/seed/`)을 이미지에 넣어 두어 그대로 동작합니다(날씨·혼잡도 같은 실시간 값만 빠질 수 있음).
- 메모리 512MB에서 시험해 봤습니다: 25초 안에 켜지고 약 280MB 사용.

---

## 1. GitHub에 올리기 (한 번)

1. github.com에서 새 저장소를 만듭니다(Private 추천). 예: `dalbit-geori`
2. 이 프로젝트 폴더를 올립니다. 올리기 전에 아래 파일이 **올라가지 않는지** 확인합니다(`.gitignore`에 들어 있음).
   - `.env`, `.env.production` (API 키·비밀번호)
   - `backend/data/`, `data/` (개발용 DB)
3. `backend/seed/`(서울시 공개 역 정보·시간표)는 **올라가야** 합니다.

## 2. Render에 서버 만들기 (한 번)

1. render.com → GitHub로 가입·로그인
2. **New → Blueprint** → 방금 만든 저장소 선택 → 저장소의 `render.yaml`을 읽어 `encore-alley` 서비스를 보여 줍니다.
3. 직접 넣어야 하는 값을 채웁니다.
   | 이름 | 값 |
   |---|---|
   | `SEOUL_API_KEY` | 서울 열린데이터광장 인증키 |
   | `TMAP_APP_KEY` | (선택) 비워 둬도 됨 |
   | `ADMIN_LOGIN_ID` | 행정 아이디 |
   | `ADMIN_PASSWORD` | **10자 이상, 개발용과 다른 비밀번호** |
   | `ADMIN_NAME` | (선택) 행정 화면에 보일 이름 |
4. **Apply** → 첫 빌드는 5~10분 걸립니다. Logs에 `Started BackendApplication`이 보이면 끝.
5. 서비스 주소를 확인합니다. 보통 `https://encore-alley.onrender.com`. 이름이 이미 쓰이고 있으면 `encore-alley-xxxx.onrender.com`처럼 바뀝니다.
   - 주소가 다르면 `frontend/vercel.json`의 `https://encore-alley.onrender.com` 부분을 그 주소로 바꾸고 GitHub에 올립니다.
6. 브라우저에서 `https://<서비스 주소>/api/v1/events/current`를 열어 글자(JSON)가 나오면 성공.

## 3. Vercel에 화면 올리기 (한 번)

1. vercel.com → GitHub로 가입·로그인
2. **Add New → Project** → 같은 저장소 선택
3. **Root Directory: `frontend`** 로 지정(나머지는 `frontend/vercel.json`이 정함) → **Deploy**
4. 프로젝트 이름이 주소가 됩니다. 예: `dalbit-geori` → `https://dalbit-geori.vercel.app`

## 4. 확인

- 휴대폰 크롬으로 `https://<프로젝트>.vercel.app` 열기 → 손님/사장님 화면이 뜨는지
  - 서버가 잠들어 있었다면 첫 화면에서 1분쯤 "불러오는 중"일 수 있습니다.
- 크롬 메뉴(⋮) → **앱 설치**, 또는 첫 화면의 **"휴대폰에 앱으로 설치"** 버튼 → 홈 화면에 달빛거리 아이콘
- 행정 화면: `https://<프로젝트>.vercel.app/admin` → Render에 넣은 행정 계정으로 로그인
- 시연용 사장님 링크: `https://<프로젝트>.vercel.app/m/demo-store-1`, 가게 코드 `test-01`~`test-05`

## 잠들지 않게 하기 (선택, 무료)

시연 날에는 서버가 잠들지 않게 10분마다 깨워 두면 좋습니다.

1. cron-job.org(무료)에 가입
2. 새 작업: URL `https://<서비스 주소>/api/v1/events/current`, 10분마다
3. 시연이 끝나면 작업을 끕니다.

Render 무료 플랜은 한 달 750시간까지라 서버 하나를 계속 켜 둬도 넘지 않습니다.

---

## 고친 뒤 다시 올리기

**GitHub에 push하면 끝입니다.** 화면(Vercel)과 서버(Render) 모두 자동으로 다시 배포됩니다.

| 바꾼 곳 | 반영까지 | 비고 |
|---|---|---|
| 화면(frontend) | 1분 안 | 설치한 앱은 다음에 열 때 새 버전 |
| 서버(backend) | 5~10분(Docker 빌드) | 새 서버가 켜질 때까지 옛 서버가 받아 줌, 다시 켜지면 데이터 초기화 |
| 서버 설정값 | Render → Environment에서 바꾸고 Save | 저장하면 다시 켜짐 |

- API를 바꿨으면 서버가 다 켜진 걸 확인하고 화면을 올립니다.
- 시연 중에는 push하지 않습니다(서버가 다시 켜지며 데이터가 초기화됨).
- 잘못 올렸으면 Vercel/Render 모두 Deployments(Events)에서 이전 배포로 되돌릴 수 있습니다.

## 시연이 끝나면

- Render → Environment에서 `DEMO_LINKS`를 `false`로 바꿉니다(누구나 아는 시연용 사장님 링크를 막음).
- cron-job.org 작업을 끕니다.

## 배포 서버에서 달라지는 점 (`application-prod.properties`)

- DB 웹 콘솔(H2 console) 꺼짐
- 시연용 사장님 링크(`demo-store-N`, `test-01~05`)는 `DEMO_LINKS=true`일 때만 열림
- 서버 설정은 Render 화면의 Environment 값으로 넣음(파일에 적지 않음)

## 나중에 카드가 생기면: AWS EC2

데이터가 남아야 하거나 잠들지 않는 서버가 필요하면 EC2로 옮길 수 있습니다.
`deploy/ec2-setup.sh`(서버 설치)와 `deploy/deploy.ps1`(PC에서 한 줄 배포)이 준비되어 있습니다.

```powershell
powershell -ExecutionPolicy Bypass -File deploy\deploy.ps1 -Server <탄력적IP> -Key C:\keys\dalbit.pem -Setup
```

EC2는 Ubuntu 24.04, t3.small, 보안 그룹 22·80·443, 탄력적 IP를 쓰고, `.env.production`에 값을 채운 뒤 실행합니다.
옮긴 뒤에는 `frontend/vercel.json`의 서버 주소가 스크립트로 `https://<IP>.sslip.io`로 바뀝니다.

---

## Ubuntu 미니PC 운영 및 Pull 기반 자동 배포 (CI/CD)

Ubuntu 미니PC(`ser5-server`)에서 Docker Compose(`dalbit-backend` + `dalbit-postgres` PostgreSQL 16) + Caddy HTTPS(`https://dalbit.ser5tack.duckdns.org`)로 운영하는 환경은 **Pull 기반 자동 배포**를 사용합니다.

```text
GitHub main push ──▶ GitHub Actions CI (H2 E2E + PostgreSQL 16 prod E2E + Docker build + CD check)
                                                      ▲
Ubuntu 미니PC systemd timer (2분 주기) ──GitHub REST API (ETag)──┘
  └─ CI 성공 + backend/ 변경 확인 → 격리된 repo에서 빌드 → dalbit-backend만 교체
     → 내부(127.0.0.1:18082) & 외부 HTTPS Health Check → 실패 시 자동 롤백
```

- **보안 원칙**: Public 저장소용 Self-hosted Runner 미사용, 외부 SSH 포트 추가 개방 없음, GitHub에 미니PC SSH 키 미등록.
- **기존 환경 보존**: `/home/deploy/services/dalbit-geori`의 `.env`, `compose.yaml`, PostgreSQL·`backend-data` 볼륨, Caddy, 타 서비스(마인크래프트 등)에 영향을 주지 않습니다.
- **설치 및 상세 운영 명령어**: [deploy/minipc/README.md](deploy/minipc/README.md) 참고.
  - 최초 설치(+ DB 안전 백업): `sudo bash deploy/minipc/install.sh`
  - 수동 검증 후 2분 타이머 활성화: `sudo systemctl enable --now dalbit-deploy.timer`
  - 자동 배포 중지: `sudo systemctl disable --now dalbit-deploy.timer`
  - 수동 롤백: `sudo -u deploy /home/deploy/dalbit-cd/bin/rollback.sh`

