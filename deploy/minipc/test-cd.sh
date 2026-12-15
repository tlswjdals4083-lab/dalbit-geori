#!/usr/bin/env bash
# Pull 기반 CD 스크립트(deploy.sh, rollback.sh, backup-db.sh) 격리 시나리오 자동 테스트
# - 운영 서버·실제 Docker·실제 GitHub API에 전혀 접근하지 않는다.
# - 임시 디렉터리에 로컬 bare Git 저장소와 Mock docker/curl을 구성해 11개 핵심 시나리오를 검증한다.
set -Eeuo pipefail

SRC_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TMP_ROOT="$(mktemp -d)"
trap 'rm -rf "$TMP_ROOT"' EXIT

MOCK_BIN="$TMP_ROOT/mock-bin"
MOCK_STATE="$TMP_ROOT/mock-state"
CD_HOME="$TMP_ROOT/dalbit-cd"
APP_DIR="$TMP_ROOT/app-dir"
ORIGIN_BARE="$TMP_ROOT/origin.git"
WORK_SRC="$TMP_ROOT/work-src"

mkdir -p "$MOCK_BIN" "$MOCK_STATE" "$CD_HOME/bin" "$CD_HOME/state" "$CD_HOME/backups" "$APP_DIR"
cp "$SRC_DIR/deploy.sh" "$SRC_DIR/rollback.sh" "$SRC_DIR/backup-db.sh" "$CD_HOME/bin/"
chmod +x "$CD_HOME/bin/"*.sh

# 운영 디렉터리(.env, compose.yaml)가 절대 수정·삭제되지 않는지 검증용
printf 'SECRET_KEY=do-not-touch\n' > "$APP_DIR/.env"
printf 'services:\n  dalbit-backend:\n    image: dalbit-backend:prod\n' > "$APP_DIR/compose.yaml"

# Mock docker 상태 초기화
printf 'sha256:img-v1-initial-00000000000000000000\n' > "$MOCK_STATE/current_image_id"
printf 'dalbit-backend:prod\n' > "$MOCK_STATE/current_image_ref"
printf 'dalbit-backend:prod\tsha256:img-v1-initial-00000000000000000000\n' > "$MOCK_STATE/images"
: > "$MOCK_STATE/docker.calls"

# --- Mock docker ---
cat > "$MOCK_BIN/docker" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
ST="$MOCK_STATE"
printf '%s\n' "$*" >> "$ST/docker.calls"

case "${1:-}" in
  inspect)
    fmt=""
    target=""
    shift
    while [ "$#" -gt 0 ]; do
      case "$1" in
        --format|-f) fmt="$2"; shift 2 ;;
        *) target="$1"; shift ;;
      esac
    done
    case "$fmt" in
      '{{.State.Running}}') echo "true" ;;
      '{{.Image}}') cat "$ST/current_image_id" ;;
      '{{.Config.Image}}') cat "$ST/current_image_ref" ;;
      *'com.docker.compose.project'*) echo "dalbit-geori" ;;
      *'com.docker.compose.service'*) echo "dalbit-backend" ;;
      *) echo "unknown" ;;
    esac
    ;;
  image)
    shift
    if [ "${1:-}" = "inspect" ]; then
      shift
      fmt=""
      target=""
      while [ "$#" -gt 0 ]; do
        case "$1" in
          --format|-f) fmt="$2"; shift 2 ;;
          *) target="$1"; shift ;;
        esac
      done
      line="$(grep -F "$target" "$ST/images" | tail -n 1 || true)"
      [ -n "$line" ] || exit 1
      img_id="$(printf '%s' "$line" | cut -f2)"
      if [ "$fmt" = "{{.Id}}" ]; then echo "$img_id"; else echo "$line"; fi
    fi
    ;;
  tag)
    src="$2"; dst="$3"
    line="$(grep -F "$src" "$ST/images" | tail -n 1 || true)"
    [ -n "$line" ] || exit 1
    img_id="$(printf '%s' "$line" | cut -f2)"
    printf '%s\t%s\n' "$dst" "$img_id" >> "$ST/images"
    ;;
  build)
    if [ "${MOCK_BUILD_FAIL:-0}" = "1" ]; then
      echo "mock docker build failed" >&2
      exit 1
    fi
    tag=""
    shift
    while [ "$#" -gt 0 ]; do
      if [ "$1" = "-t" ]; then tag="$2"; shift 2; else shift; fi
    done
    seq_n=1
    if [ -f "$ST/build_seq" ]; then seq_n=$(( $(cat "$ST/build_seq") + 1 )); fi
    echo "$seq_n" > "$ST/build_seq"
    new_id="sha256:img-build-${seq_n}-00000000000000000000"
    printf '%s\t%s\n' "$tag" "$new_id" >> "$ST/images"
    ;;
  compose)
    # dalbit-postgres 재생성 금지 및 --no-deps --no-build 검증
    if printf '%s' "$*" | grep -q "dalbit-postgres"; then
      echo "ERROR: dalbit-postgres must not be recreated!" >&2
      exit 99
    fi
    if ! printf '%s' "$*" | grep -q -- "--no-deps"; then
      echo "ERROR: missing --no-deps" >&2
      exit 98
    fi
    if ! printf '%s' "$*" | grep -q -- "--no-build"; then
      echo "ERROR: missing --no-build" >&2
      exit 97
    fi
    ref="$(cat "$ST/current_image_ref")"
    img_id="$(awk -F'\t' -v r="$ref" '$1==r{id=$2} END{print id}' "$ST/images")"
    printf '%s\n' "$img_id" > "$ST/current_image_id"
    ;;
  exec)
    # pg_dump 출력 목업
    cat <<'SQL'
--
-- PostgreSQL database dump
--
CREATE TABLE test_keep (id int);
--
-- PostgreSQL database dump complete
--
SQL
    ;;
  rmi)
    exit 0
    ;;
  *)
    exit 0
    ;;
esac
EOF
chmod +x "$MOCK_BIN/docker"

# --- Mock curl ---
cat > "$MOCK_BIN/curl" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
ST="$MOCK_STATE"
out_file=""
hdr_file=""
in_etag=""
write_fmt=""
url=""

while [ "$#" -gt 0 ]; do
  case "$1" in
    -o) out_file="$2"; shift 2 ;;
    -D) hdr_file="$2"; shift 2 ;;
    -w) write_fmt="$2"; shift 2 ;;
    -H)
      case "$2" in
        If-None-Match:*) in_etag="${2#If-None-Match: }" ;;
      esac
      shift 2
      ;;
    --max-time) shift 2 ;;
    -sS|-s|-S|-f|-fsS) shift ;;
    http://*|https://*) url="$1"; shift ;;
    *) shift ;;
  esac
done

[ -n "$hdr_file" ] && : > "$hdr_file"
[ -n "$out_file" ] && : > "$out_file"

emit() {
  local code="$1" body="$2" etag="${3:-}"
  if [ -n "$hdr_file" ]; then
    printf 'HTTP/1.1 %s OK\r\n' "$code" > "$hdr_file"
    [ -n "$etag" ] && printf 'ETag: %s\r\n' "$etag" >> "$hdr_file"
  fi
  if [ -n "$out_file" ]; then
    printf '%s' "$body" > "$out_file"
  else
    printf '%s' "$body"
  fi
  if [ "$write_fmt" = "%{http_code}" ]; then
    printf '%s' "$code"
  fi
}

case "$url" in
  *"/commits/"*)
    if [ "${MOCK_GH_ERROR:-0}" != "0" ]; then
      emit "$MOCK_GH_ERROR" '{"message":"error"}'
      exit 0
    fi
    cur_etag="$(cat "$ST/commit_etag")"
    if [ -n "$in_etag" ] && [ "$in_etag" = "$cur_etag" ]; then
      emit "304" "" "$cur_etag"
      exit 0
    fi
    sha="$(cat "$ST/remote_sha")"
    emit "200" "{\"sha\":\"${sha}\"}" "$cur_etag"
    ;;
  *"/actions/workflows/"*)
    if [ "${MOCK_GH_ERROR:-0}" != "0" ]; then
      emit "$MOCK_GH_ERROR" '{"message":"error"}'
      exit 0
    fi
    emit "200" "$(cat "$ST/ci_runs.json")"
    ;;
  "http://127.0.0.1:18082"*)
    cur_id="$(cat "$ST/current_image_id")"
    bad_id="$(cat "$ST/bad_image_id" 2>/dev/null || true)"
    if [ -n "$bad_id" ] && [ "$cur_id" = "$bad_id" ]; then
      emit "500" '{"error":"boom"}'
    elif [ "${MOCK_HEALTH_FAIL_NEW:-0}" = "1" ] && [ "$cur_id" != "sha256:img-v1-initial-00000000000000000000" ] && [ "$cur_id" != "$(cat "$ST/good_rollback_id" 2>/dev/null || true)" ]; then
      emit "500" '{"error":"unhealthy"}'
    else
      emit "200" '{"eventId":1,"name":"test"}'
    fi
    ;;
  "https://dalbit.ser5tack.duckdns.org"*)
    cur_id="$(cat "$ST/current_image_id")"
    if [ "${MOCK_HEALTH_FAIL_NEW:-0}" = "1" ] && [ "$cur_id" != "sha256:img-v1-initial-00000000000000000000" ] && [ "$cur_id" != "$(cat "$ST/good_rollback_id" 2>/dev/null || true)" ]; then
      emit "502" 'bad gateway'
    else
      emit "200" '{"eventId":1,"name":"test"}'
    fi
    ;;
  *)
    emit "404" '{}'
    ;;
esac
EOF
chmod +x "$MOCK_BIN/curl"

# --- 로컬 bare Git 저장소 구성 ---
git init --quiet --bare -b main "$ORIGIN_BARE" 2>/dev/null || (git init --quiet --bare "$ORIGIN_BARE" && git -C "$ORIGIN_BARE" symbolic-ref HEAD refs/heads/main)
git clone --quiet "$ORIGIN_BARE" "$WORK_SRC"
git -C "$WORK_SRC" config user.email "ci@example.com"
git -C "$WORK_SRC" config user.name "CI"
git -C "$WORK_SRC" checkout -B main >/dev/null 2>&1

mkdir -p "$WORK_SRC/backend/src/main/java/kr/dalbit/geori/domain" "$WORK_SRC/frontend/src"
cat > "$WORK_SRC/backend/Dockerfile" <<'EOF'
FROM scratch
EOF
cat > "$WORK_SRC/backend/src/main/java/kr/dalbit/geori/domain/Store.java" <<'EOF'
public class Store {
  public Long id;
  public String name;
}
EOF
echo "v1" > "$WORK_SRC/frontend/src/App.jsx"
git -C "$WORK_SRC" add -A
git -C "$WORK_SRC" commit --quiet -m "initial"
git -C "$WORK_SRC" push --quiet origin main
SHA1="$(git -C "$WORK_SRC" rev-parse HEAD)"

# 초기 상태: SHA1이 이미 운영 중
printf '%s\n' "$SHA1" > "$CD_HOME/state/last_deployed_sha"
printf '%s\n' "$SHA1" > "$CD_HOME/state/last_processed_sha"

export PATH="$MOCK_BIN:$PATH"
export MOCK_STATE CD_HOME APP_DIR
export GIT_REMOTE_URL="$ORIGIN_BARE"
export HEALTH_TIMEOUT_SEC=2
export HEALTH_INTERVAL_SEC=1
export MAX_RETRIES=2

set_remote() {
  local sha="$1" etag="$2" ci_json="$3"
  printf '%s\n' "$sha" > "$MOCK_STATE/remote_sha"
  printf '%s\n' "$etag" > "$MOCK_STATE/commit_etag"
  printf '%s\n' "$ci_json" > "$MOCK_STATE/ci_runs.json"
}

assert_eq() {
  local label="$1" actual="$2" expected="$3"
  if [ "$actual" != "$expected" ]; then
    echo "FAIL [$label]: expected='$expected', actual='$actual'" >&2
    exit 1
  fi
  echo "PASS: $label"
}

run_deploy() {
  "$CD_HOME/bin/deploy.sh" "$@"
}

# === 시나리오 1: CI 실패 커밋은 배포되지 않는다 ===
echo "b2" > "$WORK_SRC/backend/src/main/java/kr/dalbit/geori/App.java"
git -C "$WORK_SRC" add -A && git -C "$WORK_SRC" commit --quiet -m "backend change 1" && git -C "$WORK_SRC" push --quiet origin main
SHA_BE1="$(git -C "$WORK_SRC" rev-parse HEAD)"
set_remote "$SHA_BE1" '"etag-1"' "{\"workflow_runs\":[{\"id\":101,\"head_sha\":\"${SHA_BE1}\",\"head_branch\":\"main\",\"event\":\"push\",\"status\":\"completed\",\"conclusion\":\"failure\"}]}"
run_deploy
assert_eq "1. CI 실패 커밋 배포 차단" "$(cat "$CD_HOME/state/last_deployed_sha")" "$SHA1"

# === 시나리오 2: CI 진행 중 커밋은 대기(기존 유지) ===
set_remote "$SHA_BE1" '"etag-1b"' "{\"workflow_runs\":[{\"id\":102,\"head_sha\":\"${SHA_BE1}\",\"head_branch\":\"main\",\"event\":\"push\",\"status\":\"in_progress\",\"conclusion\":null}]}"
run_deploy
assert_eq "2. CI 진행 중 커밋 배포 대기" "$(cat "$CD_HOME/state/last_deployed_sha")" "$SHA1"

# === 시나리오 3: PR / 개발 브랜치 CI는 배포되지 않는다 ===
set_remote "$SHA_BE1" '"etag-1c"' "{\"workflow_runs\":[{\"id\":103,\"head_sha\":\"${SHA_BE1}\",\"head_branch\":\"feat/test\",\"event\":\"pull_request\",\"status\":\"completed\",\"conclusion\":\"success\"}]}"
run_deploy
assert_eq "3. PR/개발 브랜치 배포 차단" "$(cat "$CD_HOME/state/last_deployed_sha")" "$SHA1"

# === 시나리오 4: 네트워크 / GitHub API 오류 시 기존 서버 유지 ===
set_remote "$SHA_BE1" '"etag-1d"' "{\"workflow_runs\":[{\"id\":104,\"head_sha\":\"${SHA_BE1}\",\"head_branch\":\"main\",\"event\":\"push\",\"status\":\"completed\",\"conclusion\":\"success\"}]}"
MOCK_GH_ERROR=503 run_deploy
assert_eq "4. GitHub API 오류 시 기존 서버 유지" "$(cat "$CD_HOME/state/last_deployed_sha")" "$SHA1"

# === 시나리오 5: 백엔드 변경 + CI 성공 시 정상 배포 ===
: > "$MOCK_STATE/docker.calls"
run_deploy
assert_eq "5a. 백엔드 변경 정상 배포 SHA 기록" "$(cat "$CD_HOME/state/last_deployed_sha")" "$SHA_BE1"
assert_eq "5b. 신규 이미지 반영" "$(cat "$MOCK_STATE/current_image_id")" "sha256:img-build-1-00000000000000000000"
# 현재 정상 이미지를 롤백 기준선으로 기억
cat "$MOCK_STATE/current_image_id" > "$MOCK_STATE/good_rollback_id"

# === 시나리오 6: 동일 커밋 반복 배포 방지 (ETag 304 / last_processed) ===
: > "$MOCK_STATE/docker.calls"
run_deploy
assert_eq "6. 동일 커밋 반복 배포 방지" "$(wc -l < "$MOCK_STATE/docker.calls" | tr -d '[:space:]')" "0"

# === 시나리오 7: 프론트엔드·문서만 변경 시 백엔드 재배포 생략 ===
echo "v2" > "$WORK_SRC/frontend/src/App.jsx"
git -C "$WORK_SRC" add -A && git -C "$WORK_SRC" commit --quiet -m "frontend only" && git -C "$WORK_SRC" push --quiet origin main
SHA_FE="$(git -C "$WORK_SRC" rev-parse HEAD)"
set_remote "$SHA_FE" '"etag-fe"' "{\"workflow_runs\":[{\"id\":105,\"head_sha\":\"${SHA_FE}\",\"head_branch\":\"main\",\"event\":\"push\",\"status\":\"completed\",\"conclusion\":\"success\"}]}"
: > "$MOCK_STATE/docker.calls"
run_deploy
assert_eq "7a. 프론트만 변경 시 Docker 빌드/교체 생략" "$(wc -l < "$MOCK_STATE/docker.calls" | tr -d '[:space:]')" "0"
assert_eq "7b. last_processed_sha 갱신" "$(cat "$CD_HOME/state/last_processed_sha")" "$SHA_FE"
assert_eq "7c. last_deployed_sha는 기존 백엔드 커밋 유지" "$(cat "$CD_HOME/state/last_deployed_sha")" "$SHA_BE1"

# === 시나리오 8: Docker 빌드 실패 시 기존 컨테이너 유지 + 재시도 제한 ===
echo "b3" > "$WORK_SRC/backend/src/main/java/kr/dalbit/geori/App.java"
git -C "$WORK_SRC" add -A && git -C "$WORK_SRC" commit --quiet -m "backend build fail" && git -C "$WORK_SRC" push --quiet origin main
SHA_BF="$(git -C "$WORK_SRC" rev-parse HEAD)"
set_remote "$SHA_BF" '"etag-bf"' "{\"workflow_runs\":[{\"id\":106,\"head_sha\":\"${SHA_BF}\",\"head_branch\":\"main\",\"event\":\"push\",\"status\":\"completed\",\"conclusion\":\"success\"}]}"
: > "$MOCK_STATE/docker.calls"
MOCK_BUILD_FAIL=1 run_deploy && { echo "FAIL: build fail should return non-zero"; exit 1; } || true
MOCK_BUILD_FAIL=1 run_deploy && { echo "FAIL: build fail #2 should return non-zero"; exit 1; } || true
assert_eq "8a. 빌드 실패 시 기존 이미지 유지" "$(cat "$MOCK_STATE/current_image_id")" "sha256:img-build-1-00000000000000000000"
assert_eq "8b. 실패 횟수 기록 (2/2)" "$(cat "$CD_HOME/state/failed_count")" "2"
# 3번째 시도는 MAX_RETRIES 도달로 빌드조차 실행하지 않고 안전 종료(0)
: > "$MOCK_STATE/docker.calls"
MOCK_BUILD_FAIL=1 run_deploy
assert_eq "8c. 재시도 한도 초과 후 반복 빌드 차단" "$(wc -l < "$MOCK_STATE/docker.calls" | tr -d '[:space:]')" "0"

# === 시나리오 9: Health Check 실패 시 이전 정상 이미지로 자동 롤백 ===
echo "b4" > "$WORK_SRC/backend/src/main/java/kr/dalbit/geori/App.java"
git -C "$WORK_SRC" add -A && git -C "$WORK_SRC" commit --quiet -m "backend health fail" && git -C "$WORK_SRC" push --quiet origin main
SHA_HF="$(git -C "$WORK_SRC" rev-parse HEAD)"
set_remote "$SHA_HF" '"etag-hf"' "{\"workflow_runs\":[{\"id\":107,\"head_sha\":\"${SHA_HF}\",\"head_branch\":\"main\",\"event\":\"push\",\"status\":\"completed\",\"conclusion\":\"success\"}]}"
MOCK_HEALTH_FAIL_NEW=1 run_deploy && { echo "FAIL: health fail should return non-zero"; exit 1; } || true
assert_eq "9a. Health Check 실패 후 이전 정상 이미지 자동 롤백" "$(cat "$MOCK_STATE/current_image_id")" "sha256:img-build-1-00000000000000000000"
assert_eq "9b. 롤백 후 last_deployed_sha 유지" "$(cat "$CD_HOME/state/last_deployed_sha")" "$SHA_BE1"

# === 시나리오 10: 파괴적 DB 스키마 변경 감지 -> 사전 DB 백업 + 자동 배포 차단 ===
cat > "$WORK_SRC/backend/src/main/java/kr/dalbit/geori/domain/Store.java" <<'EOF'
public class Store {
  public Long id;
}
EOF
git -C "$WORK_SRC" add -A && git -C "$WORK_SRC" commit --quiet -m "drop field in Store entity" && git -C "$WORK_SRC" push --quiet origin main
SHA_DB="$(git -C "$WORK_SRC" rev-parse HEAD)"
set_remote "$SHA_DB" '"etag-db"' "{\"workflow_runs\":[{\"id\":108,\"head_sha\":\"${SHA_DB}\",\"head_branch\":\"main\",\"event\":\"push\",\"status\":\"completed\",\"conclusion\":\"success\"}]}"
run_deploy
assert_eq "10a. 파괴적 스키마 변경 자동 배포 중단" "$(cat "$CD_HOME/state/schema_blocked_sha")" "$SHA_DB"
assert_eq "10b. 배포 전 자동 PostgreSQL 백업 파일 생성" "$(find "$CD_HOME/backups" -name 'dalbit-*.sql.gz' | wc -l | tr -d '[:space:]')" "1"
# 수동 승인(--allow-schema-change) 시 배포 통과
run_deploy --allow-schema-change
assert_eq "10c. 수동 승인 후 스키마 변경 배포 성공" "$(cat "$CD_HOME/state/last_deployed_sha")" "$SHA_DB"

# === 시나리오 11: 수동 롤백(rollback.sh) + 운영 디렉터리(.env·compose.yaml) 보존 확인 ===
"$CD_HOME/bin/rollback.sh" --list >/dev/null
"$CD_HOME/bin/rollback.sh"
assert_eq "11a. 수동 rollback.sh 직전 정상 이미지 복원" "$(cat "$MOCK_STATE/current_image_id")" "sha256:img-build-1-00000000000000000000"
assert_eq "11b. 운영 .env 무손상 보존" "$(cat "$APP_DIR/.env")" "SECRET_KEY=do-not-touch"
assert_eq "11c. 운영 compose.yaml 무손상 보존" "$(grep -c 'dalbit-backend' "$APP_DIR/compose.yaml")" "2"

# === 시나리오 12: 중복 실행 방지(락 점유 중 실행 시 즉시 안전 종료) ===
: > "$MOCK_STATE/docker.calls"
if command -v flock >/dev/null 2>&1; then
  (
    exec 9>"$CD_HOME/state/deploy.lock"
    flock -n 9
    run_deploy --force
  )
else
  mkdir "$CD_HOME/state/deploy.lock.d"
  run_deploy --force
  rmdir "$CD_HOME/state/deploy.lock.d"
fi
assert_eq "12. 중복 실행 락 점유 시 배포 스킵" "$(wc -l < "$MOCK_STATE/docker.calls" | tr -d '[:space:]')" "0"

echo "ALL 12 ISOLATED CD SCENARIOS PASSED"
