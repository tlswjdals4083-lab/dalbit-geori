#!/usr/bin/env bash
# 달빛거리 PostgreSQL 16 안전 백업 스크립트 (pg_dump + 무결성 검증)
# - 컨테이너 내부 환경변수(POSTGRES_USER/POSTGRES_DB)를 사용하여 호스트 로그에 비밀값을 노출하지 않는다.
# - 백업 파일은 Git 저장소 밖(/home/deploy/dalbit-cd/backups)에 보관한다.
set -Eeuo pipefail

CD_HOME="${CD_HOME:-/home/deploy/dalbit-cd}"
CONFIG_FILE="${CONFIG_FILE:-$CD_HOME/config.env}"
if [ -f "$CONFIG_FILE" ]; then
  # shellcheck disable=SC1090
  source "$CONFIG_FILE"
fi

PG_CONTAINER="${PG_CONTAINER:-dalbit-postgres}"
BACKUP_DIR="${BACKUP_DIR:-$CD_HOME/backups}"
BACKUP_KEEP_DAYS="${BACKUP_KEEP_DAYS:-14}"
BACKUP_MIN_BYTES="${BACKUP_MIN_BYTES:-100}"
LABEL="${1:-manual}"

log() {
  printf '[%s] [backup-db] %s\n' "$(date '+%Y-%m-%d %H:%M:%S%z')" "$*" >&2
}

mkdir -p "$BACKUP_DIR"
chmod 700 "$BACKUP_DIR" 2>/dev/null || true

# 1. PostgreSQL 컨테이너 가동 확인
running="$(docker inspect --format '{{.State.Running}}' "$PG_CONTAINER" 2>/dev/null || echo 'false')"
if [ "$running" != "true" ]; then
  log "ERROR: PostgreSQL 컨테이너($PG_CONTAINER)가 실행 중이 아닙니다."
  exit 1
fi

ts="$(date '+%Y%m%d-%H%M%S')"
safe_label="$(printf '%s' "$LABEL" | tr -cd 'A-Za-z0-9._-')"
[ -n "$safe_label" ] || safe_label="manual"
out_file="$BACKUP_DIR/dalbit-${ts}-${safe_label}.sql.gz"
tmp_file="${out_file}.tmp"
trap 'rm -f "$tmp_file"' EXIT

log "백업 시작: container=$PG_CONTAINER, target=$out_file"

# 2. pg_dump 실행 (비밀값 노출 없이 컨테이너 내부 환경변수 사용)
docker exec "$PG_CONTAINER" sh -c \
  'pg_dump -U "${POSTGRES_USER:-postgres}" -d "${POSTGRES_DB:-postgres}" --no-owner --no-acl' \
  | gzip -9 > "$tmp_file"

# 3. 백업 무결성 검증 (gzip 무결성 + 최소 크기 + SQL 헤더/종료 마커)
if ! gzip -t "$tmp_file"; then
  log "ERROR: 백업 파일 gzip 무결성 검사에 실패했습니다."
  exit 1
fi

size="$(wc -c < "$tmp_file" | tr -d '[:space:]')"
if [ "$size" -lt "$BACKUP_MIN_BYTES" ]; then
  log "ERROR: 백업 파일 크기가 너무 작습니다 (${size} bytes < ${BACKUP_MIN_BYTES})."
  exit 1
fi

if ! gzip -dc "$tmp_file" | head -n 50 | grep -q "PostgreSQL database dump"; then
  log "ERROR: 백업 파일에서 PostgreSQL dump 헤더를 찾지 못했습니다."
  exit 1
fi

if ! gzip -dc "$tmp_file" | tail -n 30 | grep -q "PostgreSQL database dump complete"; then
  log "ERROR: 백업 파일이 정상 완료 마커 없이 잘렸습니다."
  exit 1
fi

mv "$tmp_file" "$out_file"
chmod 600 "$out_file" 2>/dev/null || true
if command -v sha256sum >/dev/null 2>&1; then
  sha256sum "$out_file" > "${out_file}.sha256"
  chmod 600 "${out_file}.sha256" 2>/dev/null || true
fi

log "백업 및 무결성 검증 완료: $out_file (${size} bytes)"

# 4. 보관 기간 초과 오래된 백업만 선택 정리 (다른 파일은 건드리지 않음)
if [ "$BACKUP_KEEP_DAYS" -gt 0 ] 2>/dev/null; then
  find "$BACKUP_DIR" -maxdepth 1 -type f \( -name 'dalbit-*.sql.gz' -o -name 'dalbit-*.sql.gz.sha256' \) \
    -mtime +"$BACKUP_KEEP_DAYS" -delete 2>/dev/null || true
fi

printf '%s\n' "$out_file"
