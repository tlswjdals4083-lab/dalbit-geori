# 달빛거리 Ubuntu 미니PC Pull 기반 CD 운영 매뉴얼

Public 저장소와 여러 서비스(Caddy, PostgreSQL, 마인크래프트 등)가 공존하는 홈서버 환경을 안전하게 지키기 위해 **Pull 기반 CD**를 사용합니다.

- GitHub에 미니PC SSH 키나 외부 SSH 포트를 열지 않습니다.
- Public 저장소에 Self-hosted Runner를 등록하지 않습니다.
- 미니PC의 `systemd timer`가 2분마다 GitHub REST API로 `main` 브랜치 최신 커밋과 GitHub Actions CI(`ci.yml`) 성공 여부를 조회한 뒤, **백엔드 변경이 있고 CI가 통과한 커밋만** 격리된 디렉터리에서 빌드·배포합니다.

---

## 1. 경로 구분 (GitHub 템플릿 vs 미니PC 실제 설치 경로)

| 구분 | 경로 | 역할 |
|---|---|---|
| GitHub 템플릿 | `deploy/minipc/` | 저장소에 보관하는 스크립트·systemd 유닛 원본 |
| 미니PC 운영 디렉터리 | `/home/deploy/services/dalbit-geori` | 기존 `compose.yaml`, `.env`, 볼륨 유지 (**CD가 절대 덮어쓰거나 삭제하지 않음**) |
| 미니PC CD 실행 파일 | `/home/deploy/dalbit-cd/bin/` | `deploy.sh`, `rollback.sh`, `backup-db.sh` (`deploy` 사용자 실행) |
| 미니PC CD 상태·저장소 | `/home/deploy/dalbit-cd/state/`, `repo/` | 배포 커밋 SHA, ETag, 실패 횟수, 이미지 이력, 격리된 Git 체크아웃 |
| 미니PC DB 백업 | `/home/deploy/dalbit-cd/backups/` | `pg_dump` gzip 백업 및 `.sha256` (14일 보관, Git 업로드 금지) |
| systemd 유닛 | `/etc/systemd/system/dalbit-deploy.{service,timer}` | 2분 주기 자동 실행 및 리소스 제한(`CPUQuota=75%`, `MemoryHigh=1536M`) |

---

## 2. 최초 설치 및 사전 검증 절차 (미니PC에서 실행)

### 2.1 사전 점검 (운영 상태 확인)
```bash
# 컨테이너 및 볼륨 확인
docker ps
docker volume ls

# 디스크·메모리 확인
df -h
free -h

# jq가 없다면 설치 (권장)
sudo apt-get update && sudo apt-get install -y jq
```

### 2.2 설치 (최초 PostgreSQL 백업 포함, 타이머는 아직 비활성)
```bash
cd /home/deploy/services/dalbit-geori
git fetch origin main
# (기존 .env, compose.yaml은 추적되지 않으므로 git pull 시 그대로 유지됨)
git pull --ff-only origin main

# 설치 실행: /home/deploy/dalbit-cd 구성 + 최초 DB 백업 + systemd 유닛 설치
sudo bash deploy/minipc/install.sh
```

### 2.3 수동 1회 검증 후 자동 배포 타이머 활성화
```bash
# 1) deploy 사용자로 수동 1회 실행 (이미 최신이면 아무 변경 없이 정상 종료)
sudo -u deploy /home/deploy/dalbit-cd/bin/deploy.sh

# 2) systemd oneshot 서비스로 1회 실행 및 로그 확인
sudo systemctl start dalbit-deploy.service
journalctl -u dalbit-deploy.service -n 50 --no-pager

# 3) 기존 서비스·HTTPS 정상 확인 후 2분 타이머 활성화
curl -fsS http://127.0.0.1:18082/api/v1/events/current
curl -fsS https://dalbit.ser5tack.duckdns.org/api/v1/events/current
sudo systemctl enable --now dalbit-deploy.timer
systemctl list-timers dalbit-deploy.timer --no-pager
```

---

## 3. 자주 쓰는 운영 명령어

### 로그 확인
```bash
journalctl -u dalbit-deploy.service -f
journalctl -u dalbit-deploy.service --since "1 hour ago" --no-pager
```

### 수동 즉시 배포
```bash
# 일반 확인 후 배포 (CI 통과 + 백엔드 변경 시)
sudo -u deploy /home/deploy/dalbit-cd/bin/deploy.sh

# 백엔드 변경 유무와 관계없이 강제 재빌드·배포 (CI 통과는 여전히 필수)
sudo -u deploy /home/deploy/dalbit-cd/bin/deploy.sh --force

# 파괴적 DB 스키마 변경을 사전 백업·호환성 검토 후 수동 승인 배포
sudo -u deploy /home/deploy/dalbit-cd/bin/deploy.sh --allow-schema-change
```

### 자동 배포 일시 중지 / 재개
```bash
# 자동 배포 중지
sudo systemctl disable --now dalbit-deploy.timer

# 자동 배포 재개
sudo systemctl enable --now dalbit-deploy.timer
```

### 수동 DB 백업 및 롤백
```bash
# 즉시 PostgreSQL 백업 및 무결성 검증
sudo -u deploy /home/deploy/dalbit-cd/bin/backup-db.sh manual

# 보관된 배포 이미지 목록 보기 (최소 3개 이상 보관)
sudo -u deploy /home/deploy/dalbit-cd/bin/rollback.sh --list

# 직전 정상 이미지로 롤백 + Health Check
sudo -u deploy /home/deploy/dalbit-cd/bin/rollback.sh

# 특정 이미지 태그로 롤백
sudo -u deploy /home/deploy/dalbit-cd/bin/rollback.sh --target <이미지태그>
```

---

## 4. 배포 및 롤백 정책 요약
- **중복 실행 방지**: `flock` 기반 락으로 동시 실행 차단.
- **GitHub API Rate Limit 보호**: `If-None-Match` (ETag) 조건부 요청을 사용해 새 커밋이 없는 `304` 응답은 Rate Limit을 소모하지 않습니다. 필요 시 `/home/deploy/dalbit-cd/config.env`에 읽기 전용 `GITHUB_TOKEN`을 추가할 수 있습니다.
- **CI 성공 필수**: `main` 브랜치 `push` 이벤트 + 정확히 일치하는 `head_sha`의 `ci.yml` 실행이 `completed` + `success`일 때만 배포합니다. PR·개발 브랜치·진행 중·실패 커밋은 무시합니다.
- **프론트엔드·문서 변경 생략**: 마지막 배포 커밋 이후 `backend/` 하위 변경이 없으면 백엔드 재배포를 생략합니다.
- **무중단 보호 및 롤백**: 후보 태그로 `docker build`가 성공한 경우에만 `docker compose up -d --no-deps --no-build --force-recreate`로 `dalbit-backend`만 교체합니다(`dalbit-postgres`와 볼륨은 절대 재생성하지 않음). 내부(`127.0.0.1:18082`) 또는 외부 HTTPS Health Check 실패 시 직전 정상 이미지로 자동 롤백하고 재검증합니다.
- **동일 커밋 무한 재시도 차단**: 같은 커밋이 `MAX_RETRIES`(기본 2회) 연속 실패하면 자동 재시도를 중단합니다.
- **파괴적 DB 스키마 변경 차단**: `domain/` 엔티티 삭제·필드 삭제/타입 변경·`DROP`/`ALTER` DDL 감지 시 자동 백업 후 자동 배포를 중단하고 수동 승인을 요구합니다. 운영 DB 복구는 절대 자동 실행하지 않습니다.
