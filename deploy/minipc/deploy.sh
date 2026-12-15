#!/usr/bin/env bash
# 달빛거리 Ubuntu 미니PC Pull 기반 백엔드 자동 배포 스크립트
# - GitHub REST API로 main 브랜치 최신 커밋과 CI(ci.yml) 성공 여부를 확인한다.
# - 기존 운영 디렉터리(/home/deploy/services/dalbit-geori)의 .env, compose.yaml, DB 볼륨을 보존한다.
# - 격리된 Git 저장소(/home/deploy/dalbit-cd/repo)에서 CI 통과 SHA만 빌드하고, 성공 시 dalbit-backend만 교체한다.
# - Health Check 실패 시 이전 정상 이미지로 자동 롤백하며, 동일 커밋 무한 재시도를 방지한다.
set -Eeuo pipefail

BIN_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CD_HOME="${CD_HOME:-/home/deploy/dalbit-cd}"
CONFIG_FILE="${CONFIG_FILE:-$CD_HOME/config.env}"
if [ -f "$CONFIG_FILE" ]; then
  # shellcheck disable=SC1090
  source "$CONFIG_FILE"
fi

GITHUB_REPO="${GITHUB_REPO:-tlswjdals4083-lab/dalbit-geori}"
GITHUB_API_BASE="${GITHUB_API_BASE:-https://api.github.com}"
GIT_REMOTE_URL="${GIT_REMOTE_URL:-https://github.com/${GITHUB_REPO}.git}"
TARGET_BRANCH="${TARGET_BRANCH:-main}"
CI_WORKFLOW_FILE="${CI_WORKFLOW_FILE:-ci.yml}"

APP_DIR="${APP_DIR:-/home/deploy/services/dalbit-geori}"
STATE_DIR="${STATE_DIR:-$CD_HOME/state}"
REPO_DIR="${REPO_DIR:-$CD_HOME/repo}"
BACKEND_CONTAINER="${BACKEND_CONTAINER:-dalbit-backend}"
PG_CONTAINER="${PG_CONTAINER:-dalbit-postgres}"
INTERNAL_HEALTH_URL="${INTERNAL_HEALTH_URL:-http://127.0.0.1:18082/api/v1/events/current}"
EXTERNAL_HEALTH_URL="${EXTERNAL_HEALTH_URL:-https://dalbit.ser5tack.duckdns.org/api/v1/events/current}"

HEALTH_TIMEOUT_SEC="${HEALTH_TIMEOUT_SEC:-90}"
HEALTH_INTERVAL_SEC="${HEALTH_INTERVAL_SEC:-3}"
MAX_RETRIES="${MAX_RETRIES:-2}"
KEEP_IMAGES="${KEEP_IMAGES:-5}"
BACKEND_PATHS_REGEX="${BACKEND_PATHS_REGEX:-^backend/}"
ALLOW_SCHEMA_CHANGE="${ALLOW_SCHEMA_CHANGE:-false}"
FORCE_DEPLOY="${FORCE_DEPLOY:-0}"

# 최소 3개 배포 이미지 버전 보관 보장
if [ "$KEEP_IMAGES" -lt 3 ] 2>/dev/null; then
  KEEP_IMAGES=3
fi

LOCK_FILE="$STATE_DIR/deploy.lock"
LAST_PROCESSED_FILE="$STATE_DIR/last_processed_sha"
LAST_DEPLOYED_FILE="$STATE_DIR/last_deployed_sha"
LAST_DEPLOYED_AT_FILE="$STATE_DIR/last_deployed_at"
COMMIT_ETAG_FILE="$STATE_DIR/main_commit.etag"
FAILED_SHA_FILE="$STATE_DIR/failed_sha"
FAILED_COUNT_FILE="$STATE_DIR/failed_count"
SCHEMA_BLOCKED_FILE="$STATE_DIR/schema_blocked_sha"
HISTORY_FILE="$STATE_DIR/image_history.tsv"

while [ "$#" -gt 0 ]; do
  case "$1" in
    --force)
      FORCE_DEPLOY=1
      shift
      ;;
    --allow-schema-change)
      ALLOW_SCHEMA_CHANGE="true"
      shift
      ;;
    -h|--help)
      echo "사용법: $0 [--force] [--allow-schema-change]"
      exit 0
      ;;
    *)
      printf '알 수 없는 옵션: %s\n' "$1" >&2
      exit 2
      ;;
  esac
done

log() {
  printf '[%s] [deploy] %s\n' "$(date '+%Y-%m-%d %H:%M:%S%z')" "$*" >&2
}

mkdir -p "$STATE_DIR"
chmod 700 "$STATE_DIR" 2>/dev/null || true

# 1. 중복 실행 방지 (flock 우선, 미설치 환경은 mkdir 원자적 락 폴백)
LOCK_DIR=""
cleanup_lock() {
  if [ -n "$LOCK_DIR" ]; then
    rmdir "$LOCK_DIR" 2>/dev/null || true
  fi
}
if command -v flock >/dev/null 2>&1; then
  exec 9>"$LOCK_FILE"
  if ! flock -n 9; then
    log "이미 다른 배포 프로세스가 실행 중입니다. 이번 주기를 건너뜁니다."
    exit 0
  fi
else
  LOCK_DIR="${LOCK_FILE}.d"
  if ! mkdir "$LOCK_DIR" 2>/dev/null; then
    log "이미 다른 배포 프로세스가 실행 중입니다. 이번 주기를 건너뜁니다."
    exit 0
  fi
  trap cleanup_lock EXIT
fi

# JSON 파서 자동 감지 (jq -> 실제 동작하는 python3 -> node)
JSON_TOOL=""
if command -v jq >/dev/null 2>&1 && jq --version >/dev/null 2>&1; then
  JSON_TOOL="jq"
elif command -v python3 >/dev/null 2>&1 && python3 -c 'import json' >/dev/null 2>&1; then
  JSON_TOOL="python3"
elif command -v node >/dev/null 2>&1 && node -v >/dev/null 2>&1; then
  JSON_TOOL="node"
fi

json_extract_commit_sha() {
  local file="$1"
  case "$JSON_TOOL" in
    jq)
      jq -r '.sha // empty' "$file" 2>/dev/null || true
      ;;
    python3)
      python3 -c 'import json,sys; d=json.load(sys.stdin); print(d.get("sha") or "")' < "$file" 2>/dev/null || true
      ;;
    node)
      node -e 'const fs=require("fs"); const d=JSON.parse(fs.readFileSync(0,"utf8")); console.log(d && d.sha ? d.sha : "")' < "$file" 2>/dev/null || true
      ;;
  esac
}

# main 브랜치 push + 정확한 head_sha에 일치하는 최신 CI 워크플로 실행 상태 반환: "<id>\t<status>\t<conclusion>"
json_extract_ci_run() {
  local file="$1"
  local sha="$2"
  local branch="$3"
  case "$JSON_TOOL" in
    jq)
      jq -r --arg sha "$sha" --arg br "$branch" '
        (.workflow_runs // [])
        | map(select(.head_sha == $sha and .head_branch == $br and .event == "push"))
        | .[0]
        | if . then "\(.id)\t\(.status)\t\(.conclusion // "null")" else "" end
      ' "$file" 2>/dev/null || true
      ;;
    python3)
      python3 -c '
import json,sys
d=json.load(sys.stdin)
sha,br=sys.argv[1],sys.argv[2]
runs=[r for r in d.get("workflow_runs",[]) if r.get("head_sha")==sha and r.get("head_branch")==br and r.get("event")=="push"]
if runs:
  r=runs[0]
  print("%s\t%s\t%s" % (r.get("id",""), r.get("status",""), r.get("conclusion") or "null"))
' "$sha" "$branch" < "$file" 2>/dev/null || true
      ;;
    node)
      node -e '
const fs=require("fs");
const d=JSON.parse(fs.readFileSync(0,"utf8"));
const [sha,br]=[process.argv[1],process.argv[2]];
const r=(d.workflow_runs||[]).find(x=>x.head_sha===sha && x.head_branch===br && x.event==="push");
if (r) console.log(r.id + "\t" + r.status + "\t" + (r.conclusion || "null"));
' "$sha" "$branch" < "$file" 2>/dev/null || true
      ;;
  esac
}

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

github_get() {
  local url="$1"
  local out_body="$2"
  local out_headers="$3"
  local etag="${4:-}"
  local -a args=(
    -sS --max-time 15
    -H "Accept: application/vnd.github+json"
    -H "X-GitHub-Api-Version: 2022-11-28"
    -H "User-Agent: dalbit-geori-minipc-cd"
    -D "$out_headers"
    -o "$out_body"
    -w '%{http_code}'
  )
  # 선택적 읽기 전용 토큰이 있으면 사용 (절대 로그에 출력하지 않음)
  if [ -n "${GITHUB_TOKEN:-}" ]; then
    args+=(-H "Authorization: Bearer ${GITHUB_TOKEN}")
  fi
  if [ -n "$etag" ]; then
    args+=(-H "If-None-Match: ${etag}")
  fi
  curl "${args[@]}" "$url" 2>/dev/null || echo '000'
}

record_failure() {
  local sha="$1"
  local prev_sha=""
  local prev_cnt=0
  if [ -f "$FAILED_SHA_FILE" ]; then prev_sha="$(cat "$FAILED_SHA_FILE")"; fi
  if [ -f "$FAILED_COUNT_FILE" ]; then prev_cnt="$(cat "$FAILED_COUNT_FILE")"; fi
  if [ "$prev_sha" = "$sha" ]; then
    prev_cnt=$((prev_cnt + 1))
  else
    prev_cnt=1
  fi
  printf '%s\n' "$sha" > "$FAILED_SHA_FILE"
  printf '%s\n' "$prev_cnt" > "$FAILED_COUNT_FILE"
  log "실패 기록 저장: sha=${sha:0:7}, count=${prev_cnt}/${MAX_RETRIES}"
}

clear_failure() {
  rm -f "$FAILED_SHA_FILE" "$FAILED_COUNT_FILE" "$SCHEMA_BLOCKED_FILE"
}

record_image_history() {
  local sha="$1"
  local tag="$2"
  local img_id="$3"
  local ts
  ts="$(date '+%Y-%m-%dT%H:%M:%S%z')"
  printf '%s\t%s\t%s\t%s\n' "$ts" "$sha" "$tag" "$img_id" >> "$HISTORY_FILE"
}

prune_old_cd_images() {
  # 최근 KEEP_IMAGES(최소 3개) 배포 버전은 유지하고, 그 이전의 CD 전용 백업/후보 태그만 선택 정리한다.
  # 전역 docker system prune은 절대 사용하지 않는다.
  if [ ! -f "$HISTORY_FILE" ]; then return 0; fi
  local total
  total="$(wc -l < "$HISTORY_FILE" | tr -d '[:space:]')"
  if [ "$total" -le "$KEEP_IMAGES" ]; then return 0; fi

  local drop_count=$((total - KEEP_IMAGES))
  local active_id
  active_id="$(docker inspect --format '{{.Image}}' "$BACKEND_CONTAINER" 2>/dev/null || true)"
  local keep_tmp
  keep_tmp="$(mktemp)"
  tail -n "$KEEP_IMAGES" "$HISTORY_FILE" > "$keep_tmp"

  head -n "$drop_count" "$HISTORY_FILE" | while IFS=$'\t' read -r _ts _sha old_tag old_id; do
    [ -n "$old_tag" ] || continue
    # 현재 실행 중이거나 최근 KEEP_IMAGES에 포함된 이미지 ID는 보존
    if [ "$old_id" = "$active_id" ] || grep -Fq "$old_id" "$keep_tmp"; then
      continue
    fi
    # CD가 만든 전용 태그(:prev- 또는 :sha-)만 정리
    case "$old_tag" in
      *:prev-*|*:sha-*)
        docker rmi "$old_tag" >/dev/null 2>&1 || true
        ;;
    esac
  done
  mv "$keep_tmp" "$HISTORY_FILE"
}

# 2. GitHub main 브랜치 최신 커밋 SHA 조회 (ETag로 304 Not Modified 시 Rate Limit 절약)
tmp_commit="$(mktemp)"
tmp_hdr="$(mktemp)"
tmp_ci="$(mktemp)"
tmp_ci_hdr="$(mktemp)"
cleanup_all() {
  rm -f "$tmp_commit" "$tmp_hdr" "$tmp_ci" "$tmp_ci_hdr"
  cleanup_lock
}
trap cleanup_all EXIT

prev_etag=""
if [ "$FORCE_DEPLOY" -ne 1 ] && [ -f "$COMMIT_ETAG_FILE" ] && [ -f "$LAST_PROCESSED_FILE" ]; then
  prev_etag="$(cat "$COMMIT_ETAG_FILE")"
fi

commit_url="${GITHUB_API_BASE}/repos/${GITHUB_REPO}/commits/${TARGET_BRANCH}"
commit_http="$(github_get "$commit_url" "$tmp_commit" "$tmp_hdr" "$prev_etag")"

if [ "$commit_http" = "304" ]; then
  # 새 커밋 없음 (GitHub Rate Limit 차감 없음)
  exit 0
fi

if [ "$commit_http" != "200" ]; then
  log "WARN: GitHub 커밋 조회 실패 (HTTP $commit_http). 네트워크 또는 Rate Limit 문제일 수 있어 현재 서버를 유지합니다."
  exit 0
fi

target_sha="$(json_extract_commit_sha "$tmp_commit")"
if [ -z "$target_sha" ] || ! printf '%s' "$target_sha" | grep -Eq '^[0-9a-f]{40}$'; then
  log "WARN: 유효하지 않은 커밋 SHA 응답입니다. 현재 서버를 유지합니다."
  exit 0
fi
short_sha="${target_sha:0:7}"

new_etag="$(grep -i '^etag:' "$tmp_hdr" | head -n 1 | sed -E 's/^[^:]+:[[:space:]]*//; s/\r$//' || true)"

# 3~4. 이미 처리된 커밋인지 확인
last_processed=""
if [ -f "$LAST_PROCESSED_FILE" ]; then last_processed="$(cat "$LAST_PROCESSED_FILE")"; fi
if [ "$FORCE_DEPLOY" -ne 1 ] && [ "$target_sha" = "$last_processed" ]; then
  [ -n "$new_etag" ] && printf '%s\n' "$new_etag" > "$COMMIT_ETAG_FILE"
  exit 0
fi

# 실패 재시도 제한 확인 (동일 커밋 무한 반복 배포 방지)
if [ "$FORCE_DEPLOY" -ne 1 ] && [ -f "$FAILED_SHA_FILE" ] && [ -f "$FAILED_COUNT_FILE" ]; then
  failed_sha="$(cat "$FAILED_SHA_FILE")"
  failed_cnt="$(cat "$FAILED_COUNT_FILE")"
  if [ "$failed_sha" = "$target_sha" ] && [ "$failed_cnt" -ge "$MAX_RETRIES" ]; then
    log "WARN: 커밋 ${short_sha}은 이미 ${failed_cnt}회 실패하여 자동 재시도를 중단했습니다. 새 커밋을 push하거나 수동으로 --force 실행하세요."
    exit 0
  fi
fi

# 파괴적 DB 스키마 변경 수동 승인 대기 확인
if [ "$ALLOW_SCHEMA_CHANGE" != "true" ] && [ -f "$SCHEMA_BLOCKED_FILE" ]; then
  blocked_sha="$(cat "$SCHEMA_BLOCKED_FILE")"
  if [ "$blocked_sha" = "$target_sha" ]; then
    log "WARN: 커밋 ${short_sha}은 DB 스키마 변경 수동 승인 대기 중입니다. 검토 후 --allow-schema-change 로 수동 배포하세요."
    exit 0
  fi
fi

# 5~7. 정확한 대상 SHA에 대한 main 브랜치 Push CI 실행 결과 확인
ci_url="${GITHUB_API_BASE}/repos/${GITHUB_REPO}/actions/workflows/${CI_WORKFLOW_FILE}/runs?branch=${TARGET_BRANCH}&event=push&head_sha=${target_sha}&per_page=10"
ci_http="$(github_get "$ci_url" "$tmp_ci" "$tmp_ci_hdr")"
if [ "$ci_http" != "200" ]; then
  log "WARN: GitHub Actions CI 조회 실패 (HTTP $ci_http). 현재 서버를 유지합니다."
  exit 0
fi

ci_info="$(json_extract_ci_run "$tmp_ci" "$target_sha" "$TARGET_BRANCH")"
if [ -z "$ci_info" ]; then
  log "INFO: 커밋 ${short_sha}에 대한 ${TARGET_BRANCH} push CI 실행이 아직 없습니다. 현재 서버를 유지합니다."
  exit 0
fi

IFS=$'\t' read -r run_id run_status run_conclusion <<< "$ci_info"
if [ "$run_status" != "completed" ]; then
  log "INFO: 커밋 ${short_sha} CI 실행(#${run_id})이 진행 중입니다 (status=${run_status}). 완료 후 배포합니다."
  exit 0
fi

if [ "$run_conclusion" != "success" ]; then
  log "WARN: 커밋 ${short_sha} CI 실행(#${run_id})이 성공하지 않았습니다 (conclusion=${run_conclusion}). 배포를 차단하고 현재 서버를 유지합니다."
  exit 0
fi

log "CI 통과 확인: sha=${short_sha}, workflow=${CI_WORKFLOW_FILE}, run_id=${run_id}"

# 격리된 Git 저장소 동기화 (운영 디렉터리 $APP_DIR의 .env·compose.yaml을 전혀 건드리지 않음)
if [ ! -d "$REPO_DIR/.git" ]; then
  log "격리된 배포용 Git 저장소 초기화: $REPO_DIR"
  git clone --quiet --no-checkout "$GIT_REMOTE_URL" "$REPO_DIR"
fi

if ! git -C "$REPO_DIR" fetch --quiet origin "$TARGET_BRANCH"; then
  log "WARN: Git fetch 실패(네트워크 오류). 현재 서버를 유지합니다."
  exit 0
fi

if ! git -C "$REPO_DIR" cat-file -e "${target_sha}^{commit}" 2>/dev/null; then
  log "WARN: 대상 커밋(${short_sha})을 fetch된 저장소에서 찾지 못했습니다. 현재 서버를 유지합니다."
  exit 0
fi

# 8~9. 백엔드 변경 사항 확인 (프론트엔드·문서만 변경 시 재배포 생략)
last_deployed=""
if [ -f "$LAST_DEPLOYED_FILE" ]; then last_deployed="$(cat "$LAST_DEPLOYED_FILE")"; fi

changed_files=""
if [ "$FORCE_DEPLOY" -ne 1 ] && [ -n "$last_deployed" ] && git -C "$REPO_DIR" cat-file -e "${last_deployed}^{commit}" 2>/dev/null; then
  changed_files="$(git -C "$REPO_DIR" diff --name-only "$last_deployed" "$target_sha")"
  if [ -z "$changed_files" ] || ! printf '%s\n' "$changed_files" | grep -Eq "$BACKEND_PATHS_REGEX"; then
    log "백엔드 변경 사항이 없습니다(프론트엔드/문서/기타만 변경). 백엔드 재배포를 생략합니다: ${last_deployed:0:7}..${short_sha}"
    printf '%s\n' "$target_sha" > "$LAST_PROCESSED_FILE"
    [ -n "$new_etag" ] && printf '%s\n' "$new_etag" > "$COMMIT_ETAG_FILE"
    clear_failure
    exit 0
  fi
fi

# DB 스키마 변경 감지 및 백업/호환성 보호 (요구사항 8)
if [ -n "$last_deployed" ] && git -C "$REPO_DIR" cat-file -e "${last_deployed}^{commit}" 2>/dev/null; then
  schema_files="$(printf '%s\n' "$changed_files" | grep -E '^backend/src/main/java/kr/dalbit/geori/domain/|^backend/src/main/resources/db/' || true)"
  if [ -n "$schema_files" ]; then
    log "DB 엔티티/스키마 관련 파일 변경 감지: $(printf '%s' "$schema_files" | tr '\n' ' ')"
    if [ -x "$BIN_DIR/backup-db.sh" ]; then
      if ! "$BIN_DIR/backup-db.sh" "pre-${short_sha}" >/dev/null; then
        log "ERROR: 스키마 변경 배포 전 PostgreSQL 백업에 실패하여 배포를 중단합니다."
        record_failure "$target_sha"
        exit 1
      fi
    fi

    # 파괴적 변경 패턴 감지 (기존 엔티티 파일 삭제, 필드 삭제/타입 변경, @Table/@Column 변경, DROP/ALTER DDL)
    destructive=0
    if git -C "$REPO_DIR" diff --diff-filter=DR --name-only "$last_deployed" "$target_sha" -- 'backend/src/main/java/kr/dalbit/geori/domain/' 'backend/src/main/resources/db/' | grep -q .; then
      destructive=1
    fi
    schema_diff="$(git -C "$REPO_DIR" diff "$last_deployed" "$target_sha" -- 'backend/src/main/java/kr/dalbit/geori/domain/' 'backend/src/main/resources/db/')"
    if printf '%s\n' "$schema_diff" | grep -E '^-([[:space:]]*(public|private|protected)?[[:space:]]*[A-Za-z0-9_<>,?]+[[:space:]]+[a-z][A-Za-z0-9_]*[[:space:]]*(=|;)|[[:space:]]*@(Column|Table|Id|JoinColumn))' >/dev/null 2>&1; then
      destructive=1
    fi
    if printf '%s\n' "$schema_diff" | grep -Eiq '^\+.*(DROP[[:space:]]+(TABLE|COLUMN)|ALTER[[:space:]]+TABLE.*(DROP|TYPE|RENAME))'; then
      destructive=1
    fi

    if [ "$destructive" -eq 1 ] && [ "$ALLOW_SCHEMA_CHANGE" != "true" ]; then
      printf '%s\n' "$target_sha" > "$SCHEMA_BLOCKED_FILE"
      log "ERROR: 이미지 롤백만으로 복원할 수 없는 파괴적 DB 스키마 변경이 감지되어 자동 배포를 중단합니다 (sha=${short_sha}). 백업과 호환성을 확인한 뒤 수동으로 ALLOW_SCHEMA_CHANGE=true deploy.sh --allow-schema-change 를 실행하세요."
      exit 0
    fi
  fi
fi

# 정확한 CI 통과 커밋 SHA 체크아웃
git -C "$REPO_DIR" checkout --quiet --force --detach "$target_sha"

# 10. 기존 정상 운영 이미지 ID·태그 및 Compose 메타데이터 저장
prev_image_id="$(docker inspect --format '{{.Image}}' "$BACKEND_CONTAINER" 2>/dev/null || true)"
prev_image_ref="$(docker inspect --format '{{.Config.Image}}' "$BACKEND_CONTAINER" 2>/dev/null || true)"
compose_project="$(docker inspect --format '{{index .Config.Labels "com.docker.compose.project"}}' "$BACKEND_CONTAINER" 2>/dev/null || true)"
backend_service="$(docker inspect --format '{{index .Config.Labels "com.docker.compose.service"}}' "$BACKEND_CONTAINER" 2>/dev/null || true)"

if [ -z "$prev_image_id" ] || [ -z "$prev_image_ref" ] || [ -z "$compose_project" ] || [ -z "$backend_service" ]; then
  log "ERROR: 운영 컨테이너($BACKEND_CONTAINER)의 Docker/Compose 정보를 읽지 못했습니다. 배포를 중단합니다."
  record_failure "$target_sha"
  exit 1
fi

image_repo="${prev_image_ref%:*}"
ts_tag="$(date '+%Y%m%d%H%M%S')"
prev_short="${last_deployed:-unknown}"
prev_short="${prev_short:0:7}"
prev_backup_tag="${image_repo}:prev-${ts_tag}-${prev_short}"
candidate_tag="${image_repo}:sha-${short_sha}"

docker tag "$prev_image_id" "$prev_backup_tag"
log "기존 정상 이미지 보관: id=${prev_image_id:0:19}, tag=${prev_backup_tag} (service=${backend_service}, project=${compose_project})"

# 11. 새 Docker 이미지 빌드 (후보 태그로 먼저 빌드 — 실패 시 기존 컨테이너·이미지 무영향)
log "새 백엔드 Docker 이미지 빌드 시작: sha=${short_sha}, tag=${candidate_tag}"
if ! docker build -f "$REPO_DIR/backend/Dockerfile" -t "$candidate_tag" "$REPO_DIR/backend"; then
  log "ERROR: Docker 이미지 빌드 실패(sha=${short_sha}). 기존 컨테이너($BACKEND_CONTAINER)를 그대로 유지합니다."
  record_failure "$target_sha"
  exit 1
fi

new_image_id="$(docker image inspect --format '{{.Id}}' "$candidate_tag")"
log "Docker 이미지 빌드 성공: id=${new_image_id:0:19}"

# 12~13. 빌드 성공 후 dalbit-backend 컨테이너만 교체 (PostgreSQL 컨테이너 절대 재생성 안 함)
docker tag "$candidate_tag" "$prev_image_ref"
log "컨테이너 교체 시작: ${backend_service} (--no-deps --no-build --force-recreate)"
if ! docker compose --project-directory "$APP_DIR" -p "$compose_project" \
  up -d --no-deps --no-build --force-recreate "$backend_service"; then
  log "ERROR: 컨테이너 교체 실패. 이전 정상 이미지(${prev_backup_tag})로 자동 롤백합니다."
  DALBIT_LOCK_HELD=1 "$BIN_DIR/rollback.sh" --target "$prev_backup_tag" || true
  record_failure "$target_sha"
  exit 1
fi

# 14~16. 내부 API Health Check + 운영 도메인 HTTPS Health Check
health_ok=1
log "내부 Health Check 시작: $INTERNAL_HEALTH_URL (최대 ${HEALTH_TIMEOUT_SEC}초)"
if ! check_health "$INTERNAL_HEALTH_URL" "$HEALTH_TIMEOUT_SEC"; then
  log "ERROR: 내부 Health Check 실패 ($INTERNAL_HEALTH_URL)"
  health_ok=0
fi

if [ "$health_ok" -eq 1 ] && [ -n "$EXTERNAL_HEALTH_URL" ]; then
  log "외부 HTTPS Health Check 시작: $EXTERNAL_HEALTH_URL"
  if ! check_health "$EXTERNAL_HEALTH_URL" 30; then
    log "ERROR: 외부 HTTPS Health Check 실패 ($EXTERNAL_HEALTH_URL)"
    health_ok=0
  fi
fi

# 18~19. Health Check 실패 시 이전 정상 이미지로 자동 롤백 및 재검증
if [ "$health_ok" -ne 1 ]; then
  log "WARN: Health Check 실패로 자동 롤백을 시작합니다 -> $prev_backup_tag"
  if DALBIT_LOCK_HELD=1 "$BIN_DIR/rollback.sh" --target "$prev_backup_tag"; then
    log "자동 롤백 및 Health Check 복구 완료 (운영 서버 정상 유지, 실패 커밋=${short_sha})"
  else
    log "CRITICAL: 자동 롤백 후에도 Health Check에 실패했습니다! 즉시 수동 점검이 필요합니다."
  fi
  record_failure "$target_sha"
  exit 1
fi

# 17 & 20. 성공 기록, 이미지 이력 보관(최소 3개 유지), 최종 결과 로그
now_iso="$(date '+%Y-%m-%dT%H:%M:%S%z')"
printf '%s\n' "$target_sha" > "$LAST_DEPLOYED_FILE"
printf '%s\n' "$target_sha" > "$LAST_PROCESSED_FILE"
printf '%s\n' "$now_iso" > "$LAST_DEPLOYED_AT_FILE"
[ -n "$new_etag" ] && printf '%s\n' "$new_etag" > "$COMMIT_ETAG_FILE"
clear_failure

# 최초 이력이 없으면 직전 정상 이미지도 함께 기록해 최소 2~3버전 이상 롤백 가능 보장
if [ ! -f "$HISTORY_FILE" ] || ! grep -Fq "$prev_image_id" "$HISTORY_FILE"; then
  record_image_history "${last_deployed:-initial}" "$prev_backup_tag" "$prev_image_id"
fi
record_image_history "$target_sha" "$candidate_tag" "$new_image_id"
prune_old_cd_images

log "배포 성공 완료: sha=${short_sha}, deployed_at=${now_iso}, image=${candidate_tag}"
