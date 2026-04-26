#!/bin/bash
set -euo pipefail

BACKUP_DIR="${BACKUP_DIR:-/backups}"
PGPASSWORD="${POSTGRES_PASSWORD}"
export PGPASSWORD

DATE=$(date +%Y%m%d_%H%M%S)
DOW=$(date +%u)  # 1=Monday ... 7=Sunday
WEEK=$(date +%V)

DAILY_DIR="${BACKUP_DIR}/daily"
WEEKLY_DIR="${BACKUP_DIR}/weekly"

mkdir -p "${DAILY_DIR}" "${WEEKLY_DIR}"

BACKUP_FILE="${DAILY_DIR}/timeleaf_${DATE}.sql.gz"
echo "Starting backup to ${BACKUP_FILE}..."
pg_dump -h "${PGHOST}" -U "${PGUSER}" "${PGDATABASE}" | gzip > "${BACKUP_FILE}"
echo "Backup completed: ${BACKUP_FILE}"

# Keep 7 daily backups
find "${DAILY_DIR}" -name "*.sql.gz" -mtime +7 -delete

# Weekly backup on Sunday
if [ "${DOW}" = "7" ]; then
  WEEKLY_FILE="${WEEKLY_DIR}/timeleaf_week${WEEK}_${DATE}.sql.gz"
  cp "${BACKUP_FILE}" "${WEEKLY_FILE}"
  echo "Weekly backup: ${WEEKLY_FILE}"
  # Keep 4 weekly backups
  find "${WEEKLY_DIR}" -name "*.sql.gz" -mtime +28 -delete
fi

echo "Backup retention cleanup complete"
