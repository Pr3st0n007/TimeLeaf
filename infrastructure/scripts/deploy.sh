#!/bin/bash
set -euo pipefail

COMPOSE_FILE="${COMPOSE_FILE:-docker-compose.prod.yml}"
IMAGE_TAG="${IMAGE_TAG:-latest}"

echo "=== TimeLeaf Deploy ==="
echo "Image tag: ${IMAGE_TAG}"

cd "$(dirname "$0")/.."

# Backup before deploy
echo "Creating pre-deploy backup..."
docker compose -f "${COMPOSE_FILE}" exec backup /backup.sh || echo "Warning: Backup failed, proceeding anyway"

# Pull new images
echo "Pulling new images..."
docker compose -f "${COMPOSE_FILE}" pull

# Restart services with new images
echo "Restarting services..."
docker compose -f "${COMPOSE_FILE}" up -d --remove-orphans

# Wait for health check
echo "Waiting for backend to be healthy..."
for i in $(seq 1 30); do
  if curl -sf http://localhost:3000/health > /dev/null 2>&1; then
    echo "Backend is healthy!"
    break
  fi
  echo "Attempt ${i}/30..."
  sleep 2
done

echo "=== Deploy complete ==="
docker compose -f "${COMPOSE_FILE}" ps
