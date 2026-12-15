#!/usr/bin/env bash
# 달빛거리 미니PC Pull 기반 CD 설치 스크립트
# - 스크립트와 상태 파일을 Git 소스 밖(/home/deploy/dalbit-cd)에 설치한다.
# - 기존 /home/deploy/services/dalbit-geori 의 .env, compose.yaml, DB 볼륨은 전혀 건드리지 않는다.
# - systemd timer는 기본으로 비활성 상태로 설치하며, 사전 검증 후 --enable-timer 로 활성화한다.
#
# 사용법:
#   sudo bash deploy/minipc/install.sh                 # 스크립트·서비스 설치 + 최초 DB 백업 (타이머는 수동 검증 후 활성화)
#   sudo bash deploy/minipc/install.sh --enable-timer  # 설치 + 2분 자동 배포 타이머 즉시 활성화
set -Eeuo pipefail

SRC_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEPLOY_USER="${DEPLOY_USER:-deploy}"
APP_DIR="${APP_DIR:-/home/${DEPLOY_USER}/services/dalbit-geori}"
CD_HOME="${CD_HOME:-/home/${DEPLOY_USER}/dalbit-cd}"
BACKEND_CONTAINER="${BACKEND_CONTAINER:-dalbit-backend}"
PG_CONTAINER="${PG_CONTAINER:-dalbit-postgres}"

ENABLE_TIMER=0
SKIP_BACKUP=0
INIT_SHA=""

while [ "$#" -gt 0 ]; do
  case "$1" in
    --enable-timer)
      ENABLE_TIMER=1
      shift
      ;;
    --skip-backup)
      SKIP_BACKUP=1
      shift
      ;;
    --init-sha)
      INIT_SHA="${2:-}"
      shift 2
      ;;
    -h|--help)
      sed -n '2,10p' "$0"
      exit 0
      ;;
    *)
      printf '알 수 없는 옵션: %s\n' "$1" >&2
      exit 2
      ;;
  esac
done

if [ "$(id -u)" -ne 0 ]; then
  echo "systemd 유닛 설치를 위해 sudo bash deploy/minipc/install.sh 로 실행해 주세요." >&2
  exit 1
fi

if ! id "$DEPLOY_USER" >/dev/null 2>&1; then
  echo "ERROR: 사용자 '$DEPLOY_USER'가 존재하지 않습니다." >&2
  exit 1
fi

echo "== 1/6 사전 환경 점검"
for cmd in docker git curl flock gzip; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "ERROR: 필수 명령어가 없습니다: $cmd" >&2
    exit 1
  fi
done
if ! command -v jq >/dev/null 2>&1 && ! command -v python3 >/dev/null 2>&1; then
  echo "ERROR: jq 또는 python3 중 하나가 필요합니다 (sudo apt-get install -y jq)." >&2
  exit 1
fi

if [ ! -f "$APP_DIR/compose.yaml" ] && [ ! -f "$APP_DIR/docker-compose.yml" ]; then
  echo "ERROR: 운영 디렉터리($APP_DIR)에서 compose.yaml을 찾지 못했습니다." >&2
  exit 1
fi

for c in "$BACKEND_CONTAINER" "$PG_CONTAINER"; do
  running="$(docker inspect --format '{{.State.Running}}' "$c" 2>/dev/null || echo 'false')"
  if [ "$running" != "true" ]; then
    echo "ERROR: 컨테이너 '$c'가 실행 중이 아닙니다. 먼저 기존 서버가 정상인지 확인하세요." >&2
    exit 1
  fi
done

echo "  - 운영 디렉터리: $APP_DIR (compose.yaml·.env 보존)"
echo "  - 실행 중 컨테이너 확인: $BACKEND_CONTAINER, $PG_CONTAINER"
df -h "$CD_HOME" 2>/dev/null || df -h "/home/$DEPLOY_USER"

echo "== 2/6 CD 전용 디렉터리 생성 ($CD_HOME)"
mkdir -p "$CD_HOME/bin" "$CD_HOME/state" "$CD_HOME/backups"
chown -R "$DEPLOY_USER:$DEPLOY_USER" "$CD_HOME"
chmod 700 "$CD_HOME" "$CD_HOME/state" "$CD_HOME/backups"

echo "== 3/6 스크립트 설치 (Git 소스와 분리)"
for f in deploy.sh rollback.sh backup-db.sh; do
  install -o "$DEPLOY_USER" -g "$DEPLOY_USER" -m 750 "$SRC_DIR/$f" "$CD_HOME/bin/$f"
  sed -i 's/\r$//' "$CD_HOME/bin/$f"
done

if [ ! -f "$CD_HOME/config.env" ]; then
  cat > "$CD_HOME/config.env" <<EOF
# 달빛거리 미니PC Pull CD 설정 (Git에 올리지 않음)
GITHUB_REPO=tlswjdals4083-lab/dalbit-geori
TARGET_BRANCH=main
CI_WORKFLOW_FILE=ci.yml
APP_DIR=${APP_DIR}
CD_HOME=${CD_HOME}
BACKEND_CONTAINER=${BACKEND_CONTAINER}
PG_CONTAINER=${PG_CONTAINER}
INTERNAL_HEALTH_URL=http://127.0.0.1:18082/api/v1/events/current
EXTERNAL_HEALTH_URL=https://dalbit.ser5tack.duckdns.org/api/v1/events/current
MAX_RETRIES=2
KEEP_IMAGES=5
# (선택) Public 저장소도 ETag(304)로 Rate Limit이 거의 들지 않지만, 필요 시 읽기 전용 PAT 추가 가능
# GITHUB_TOKEN=
EOF
  chown "$DEPLOY_USER:$DEPLOY_USER" "$CD_HOME/config.env"
  chmod 600 "$CD_HOME/config.env"
  echo "  - 기본 설정 파일 생성: $CD_HOME/config.env"
else
  echo "  - 기존 설정 파일 유지: $CD_HOME/config.env"
fi

echo "== 4/6 초기 배포 상태 커밋 SHA 기록 (불필요한 첫 재배포 방지)"
if [ -z "$INIT_SHA" ] && [ -d "$APP_DIR/.git" ]; then
  INIT_SHA="$(sudo -u "$DEPLOY_USER" git -C "$APP_DIR" rev-parse HEAD 2>/dev/null || true)"
fi
if [ -n "$INIT_SHA" ] && [ ! -f "$CD_HOME/state/last_deployed_sha" ]; then
  printf '%s\n' "$INIT_SHA" > "$CD_HOME/state/last_deployed_sha"
  printf '%s\n' "$INIT_SHA" > "$CD_HOME/state/last_processed_sha"
  chown "$DEPLOY_USER:$DEPLOY_USER" "$CD_HOME/state/last_deployed_sha" "$CD_HOME/state/last_processed_sha"
  echo "  - 현재 운영 커밋 기록: ${INIT_SHA:0:7}"
fi

if [ "$SKIP_BACKUP" -ne 1 ]; then
  echo "== 5/6 최초 자동 배포 전 PostgreSQL 안전 백업 수행"
  sudo -u "$DEPLOY_USER" CD_HOME="$CD_HOME" "$CD_HOME/bin/backup-db.sh" pre-cd-install
else
  echo "== 5/6 백업 생략 (--skip-backup)"
fi

echo "== 6/6 systemd 서비스 및 타이머 유닛 설치"
install -o root -g root -m 644 "$SRC_DIR/dalbit-deploy.service" /etc/systemd/system/dalbit-deploy.service
install -o root -g root -m 644 "$SRC_DIR/dalbit-deploy.timer" /etc/systemd/system/dalbit-deploy.timer
sed -i 's/\r$//' /etc/systemd/system/dalbit-deploy.service /etc/systemd/system/dalbit-deploy.timer
systemctl daemon-reload

if [ "$ENABLE_TIMER" -eq 1 ]; then
  systemctl enable --now dalbit-deploy.timer
  echo "설치 완료 및 2분 자동 배포 타이머가 활성화되었습니다."
  systemctl list-timers dalbit-deploy.timer --no-pager
else
  echo
  echo "설치 완료 (타이머는 아직 비활성 상태입니다)."
  echo "1) 먼저 수동 1회 점검을 실행하세요:"
  echo "   sudo -u $DEPLOY_USER $CD_HOME/bin/deploy.sh"
  echo "2) 정상 확인 후 자동 배포 타이머를 활성화하세요:"
  echo "   sudo systemctl enable --now dalbit-deploy.timer"
  echo "   systemctl list-timers dalbit-deploy.timer"
fi
