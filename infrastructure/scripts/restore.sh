#!/bin/bash
set -euo pipefail

BACKUP_FILE="${1:-}"

if [ -z "${BACKUP_FILE}" ]; then
  echo "Usage: $0 <backup-file.sql.gz>"
  echo ""
  echo "Available backups:"
  ls -la /backups/daily/ 2>/dev/null || true
  ls -la /backups/weekly/ 2>/dev/null || true
  exit 1
fi

if [ ! -f "${BACKUP_FILE}" ]; then
  echo "Error: Backup file not found: ${BACKUP_FILE}"
  exit 1
fi

PGPASSWORD="${POSTGRES_PASSWORD}"
export PGPASSWORD

echo "WARNING: This will overwrite the current database!"
echo "Restoring from: ${BACKUP_FILE}"
echo "Press Ctrl+C within 10 seconds to cancel..."
sleep 10

echo "Dropping and recreating database..."
psql -h "${PGHOST}" -U "${PGUSER}" -d postgres -c "DROP DATABASE IF EXISTS ${PGDATABASE};"
psql -h "${PGHOST}" -U "${PGUSER}" -d postgres -c "CREATE DATABASE ${PGDATABASE};"

echo "Restoring data..."
gunzip -c "${BACKUP_FILE}" | psql -h "${PGHOST}" -U "${PGUSER}" -d "${PGDATABASE}"

echo "Restore complete!"
