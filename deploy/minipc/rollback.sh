#!/usr/bin/env bash
# 달빛거리 백엔드 안전 롤백 스크립트
# - PostgreSQL 컨테이너와 볼륨, 기존 compose.yaml·.env를 절대 건드리지 않고 dalbit-backend만 이전 정상 이미지로 복원한다.
# - 사용법:
#     rollback.sh --list                     보관된 이전 정상 이미지 목록 보기
#     rollback.sh                            직전 정상 이미지로 롤백 + Health Check
#     rollback.sh --target <이미지태그|ID>   지정한 이미지로 롤백 + Health Check
set -Eeuo pipefail

CD_HOME="${CD_HOME:-/home/deploy/dalbit-cd}"
CONFIG_FILE="${CONFIG_FILE:-$CD_HOME/config.env}"
if [ -f "$CONFIG_FILE" ]; then
  # shellcheck disable=SC1090
  source "$CONFIG_FILE"
fi

APP_DIR="${APP_DIR:-/home/deploy/services/dalbit-geori}"
STATE_DIR="${STATE_DIR:-$CD_HOME/state}"
BACKEND_CONTAINER="${BACKEND_CONTAINER:-dalbit-backend}"
INTERNAL_HEALTH_URL="${INTERNAL_HEALTH_URL:-http://127.0.0.1:18082/api/v1/events/current}"
EXTERNAL_HEALTH_URL="${EXTERNAL_HEALTH_URL:-https://dalbit.ser5tack.duckdns.org/api/v1/events/current}"
HEALTH_TIMEOUT_SEC="${HEALTH_TIMEOUT_SEC:-90}"
HEALTH_INTERVAL_SEC="${HEALTH_INTERVAL_SEC:-3}"
HISTORY_FILE="$STATE_DIR/image_history.tsv"
LOCK_FILE="$STATE_DIR/deploy.lock"

log() {
  printf '[%s] [rollback] %s\n' "$(date '+%Y-%m-%d %H:%M:%S%z')" "$*" >&2
}

JSON_TOOL=""
if command -v jq >/dev/null 2>&1 && jq --version >/dev/null 2>&1; then
  JSON_TOOL="jq"
elif command -v python3 >/dev/null 2>&1 && python3 -c 'import json' >/dev/null 2>&1; then
  JSON_TOOL="python3"
elif command -v node >/dev/null 2>&1 && node -v >/dev/null 2>&1; then
  JSON_TOOL="node"
fi

is_valid_health_json() {
  local body="$1"
  case "$JSON_TOOL" in
    jq)
      printf '%s' "$body" | jq -e 'type == "object" and (.eventId | type == "number")' >/dev/null 2>&1
      ;;
    python3)
      printf '%s' "$body" | python3 -c 'import json,sys; d=json.load(sys.stdin); assert isinstance(d,dict) and isinstance(d.get("eventId"),int)' >/dev/null 2>&1
      ;;
    node)
      printf '%s' "$body" | node -e 'const fs=require("fs"); const d=JSON.parse(fs.readFileSync(0,"utf8")); if(!d || typeof d.eventId!=="number") process.exit(1)' >/dev/null 2>&1
      ;;
    *)
      printf '%s' "$body" | grep -q '"eventId"'
      ;;
  esac
}

check_health() {
  local url="$1"
  local timeout="$2"
  local elapsed=0
  local tmp_body
  tmp_body="$(mktemp)"
  while [ "$elapsed" -le "$timeout" ]; do
    local code
    code="$(curl -sS --max-time 5 -o "$tmp_body" -w '%{http_code}' "$url" 2>/dev/null || echo '000')"
    if [ "$code" = "200" ]; then
      local body
      body="$(cat "$tmp_body")"
      if is_valid_health_json "$body"; then
        rm -f "$tmp_body"
        return 0
      fi
    fi
    sleep "$HEALTH_INTERVAL_SEC"
    elapsed=$((elapsed + HEALTH_INTERVAL_SEC))
  done
  rm -f "$tmp_body"
  return 1
}

LIST_ONLY=0
TARGET_IMAGE=""
SKIP_HEALTH=0

while [ "$#" -gt 0 ]; do
  case "$1" in
    --list)
      LIST_ONLY=1
      shift
      ;;
    --target)
      TARGET_IMAGE="${2:-}"
      shift 2
      ;;
    --skip-health)
      SKIP_HEALTH=1
      shift
      ;;
    -h|--help)
      sed -n '2,8p' "$0"
      exit 0
      ;;
    *)
      log "ERROR: 알 수 없는 옵션입니다: $1"
      exit 2
      ;;
  esac
done

mkdir -p "$STATE_DIR"

if [ "$LIST_ONLY" -eq 1 ]; then
  if [ ! -f "$HISTORY_FILE" ]; then
    echo "보관된 배포 이미지 이력이 없습니다 ($HISTORY_FILE)."
    exit 0
  fi
  printf '%-20s %-12s %-45s %s\n' "TIMESTAMP" "SHA" "TAG" "IMAGE_ID"
  while IFS=$'\t' read -r ts sha tag img_id; do
    [ -n "$tag" ] || continue
    printf '%-20s %-12s %-45s %s\n' "$ts" "$sha" "$tag" "$img_id"
  done < "$HISTORY_FILE"
  exit 0
fi

# 중복 실행 방지 (deploy.sh 내부에서 호출된 경우 DALBIT_LOCK_HELD=1로 재진입 허용)
if [ "${DALBIT_LOCK_HELD:-0}" != "1" ]; then
  if command -v flock >/dev/null 2>&1; then
    exec 9>"$LOCK_FILE"
    if ! flock -n 9; then
      log "ERROR: 다른 배포 또는 롤백 작업이 이미 실행 중입니다."
      exit 1
    fi
  else
    lock_dir="${LOCK_FILE}.d"
    if ! mkdir "$lock_dir" 2>/dev/null; then
      log "ERROR: 다른 배포 또는 롤백 작업이 이미 실행 중입니다."
      exit 1
    fi
    trap 'rmdir "$lock_dir" 2>/dev/null || true' EXIT
  fi
fi

# 대상 이미지 결정 (미지정 시 history에서 현재 이미지가 아닌 가장 최근 버전 선택)
current_image_id="$(docker inspect --format '{{.Image}}' "$BACKEND_CONTAINER" 2>/dev/null || true)"
current_image_ref="$(docker inspect --format '{{.Config.Image}}' "$BACKEND_CONTAINER" 2>/dev/null || true)"
compose_project="$(docker inspect --format '{{index .Config.Labels "com.docker.compose.project"}}' "$BACKEND_CONTAINER" 2>/dev/null || true)"
backend_service="$(docker inspect --format '{{index .Config.Labels "com.docker.compose.service"}}' "$BACKEND_CONTAINER" 2>/dev/null || true)"

if [ -z "$current_image_ref" ] || [ -z "$compose_project" ] || [ -z "$backend_service" ]; then
  log "ERROR: 실행 중인 컨테이너($BACKEND_CONTAINER)에서 Compose 메타데이터를 읽지 못했습니다."
  exit 1
fi

if [ -z "$TARGET_IMAGE" ]; then
  if [ ! -f "$HISTORY_FILE" ]; then
    log "ERROR: 롤백할 이미지 이력이 없습니다. --target <이미지태그|ID>를 지정하세요."
    exit 1
  fi
  while IFS=$'\t' read -r _ts _sha tag img_id; do
    [ -n "$tag" ] || continue
    if [ "$img_id" != "$current_image_id" ] && docker image inspect "$tag" >/dev/null 2>&1; then
      TARGET_IMAGE="$tag"
    elif [ "$img_id" != "$current_image_id" ] && docker image inspect "$img_id" >/dev/null 2>&1; then
      TARGET_IMAGE="$img_id"
    fi
  done < "$HISTORY_FILE"
fi

if [ -z "$TARGET_IMAGE" ]; then
  log "ERROR: 복원 가능한 이전 정상 이미지를 찾지 못했습니다."
  exit 1
fi

if ! docker image inspect "$TARGET_IMAGE" >/dev/null 2>&1; then
  log "ERROR: 지정한 이미지가 로컬 Docker에 존재하지 않습니다: $TARGET_IMAGE"
  exit 1
fi

log "롤백 시작: service=$backend_service, project=$compose_project, target=$TARGET_IMAGE -> $current_image_ref"
docker tag "$TARGET_IMAGE" "$current_image_ref"
docker compose --project-directory "$APP_DIR" -p "$compose_project" \
  up -d --no-deps --no-build --force-recreate "$backend_service"

if [ "$SKIP_HEALTH" -eq 1 ]; then
  log "롤백 컨테이너 교체 완료 (--skip-health)"
  exit 0
fi

log "롤백 후 내부 Health Check: $INTERNAL_HEALTH_URL"
if ! check_health "$INTERNAL_HEALTH_URL" "$HEALTH_TIMEOUT_SEC"; then
  log "ERROR: 롤백 후 내부 Health Check에 실패했습니다. 수동 점검이 필요합니다."
  exit 1
fi

if [ -n "$EXTERNAL_HEALTH_URL" ]; then
  log "롤백 후 외부 HTTPS Health Check: $EXTERNAL_HEALTH_URL"
  if ! check_health "$EXTERNAL_HEALTH_URL" 30; then
    log "ERROR: 롤백 후 외부 HTTPS Health Check에 실패했습니다. Caddy 및 네트워크를 점검하세요."
    exit 1
  fi
fi

log "롤백 및 Health Check 성공: $TARGET_IMAGE"
