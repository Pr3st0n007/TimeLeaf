---
name: timeleaf-infra
description: "Set up TimeLeaf self-hosting infrastructure (Phase 4). Use when writing Docker Compose files, Caddy configuration, GitHub Actions CI/CD workflows, backup scripts, restore scripts, deploy scripts, Uptime Kuma monitoring, or .env templates. Triggers: docker compose, caddy config, HTTPS local network, tailscale hostname, backup script, pg_dump, restore script, deploy script, github actions workflow, CI/CD pipeline, uptime kuma, health check, ntfy container, production deployment, self-hosting setup."
argument-hint: "Which infrastructure component or script to create."
---

# TimeLeaf Infrastructure — Phase 4

## Project Reference
Full spec in [.github/concepts/timeleaf-concept.md](../../concepts/timeleaf-concept.md) — sections A (ADR-005), D Phase 4, G (Operations).

## Services Overview

| Service | Image | Port (internal) | Notes |
|---------|-------|-----------------|-------|
| backend | ghcr.io/timeleaf/backend:{sha} | 3000 | Fastify API |
| web | ghcr.io/timeleaf/web:{sha} | 3001 | Next.js |
| postgres | postgres:16-alpine | 5432 | |
| caddy | caddy:2-alpine | 80, 443 | Reverse proxy |
| ntfy | binwiederhier/ntfy:latest | 80 (internal) | Push server |
| uptime-kuma | louislam/uptime-kuma:1 | 3001 (internal) | Monitoring |

## Docker Compose Conventions
- All image tags **pinned to git SHA** in prod — never `latest`.
- Dev compose (`docker-compose.yml`): hot-reload mounts, dev DB, no Caddy.
- Prod compose (`docker-compose.prod.yml`): pinned images, Caddy, ntfy, uptime-kuma, backup cron.
- All services on a single `timeleaf_net` internal bridge network; only Caddy exposes 80/443 to host.
- Secrets loaded from `.env` file — never hardcoded in compose YAML.

## Caddy Configuration

```caddyfile
# Caddyfile
{
  email {$ADMIN_EMAIL}
}

# Local LAN hostname (self-signed via Caddy internal TLS)
timeleaf.local {
  tls internal
  reverse_proxy web:3001
  reverse_proxy /api/* backend:3000
  header {
    Strict-Transport-Security "max-age=31536000; includeSubDomains; preload"
    X-Content-Type-Options nosniff
    X-Frame-Options DENY
    Referrer-Policy strict-origin-when-cross-origin
  }
}

# Tailscale hostname (Let's Encrypt via Tailscale HTTPS)
timeleaf.{$TAILSCALE_HOSTNAME} {
  reverse_proxy web:3001
  reverse_proxy /api/* backend:3000
  header {
    Strict-Transport-Security "max-age=31536000; includeSubDomains; preload"
    X-Content-Type-Options nosniff
    X-Frame-Options DENY
  }
}
```

> Client devices need to trust the Caddy internal CA once for `timeleaf.local`. Export with `caddy trust` or distribute the `root.crt`.

## .env.example Template

```bash
# Database
DATABASE_URL=postgresql://timeleaf:CHANGEME@postgres:5432/timeleaf
POSTGRES_PASSWORD=CHANGEME

# JWT — generate RS256 key pair:
#   openssl genrsa -out private.pem 2048
#   openssl rsa -in private.pem -pubout -out public.pem
JWT_PRIVATE_KEY_PATH=/secrets/private.pem
JWT_PUBLIC_KEY_PATH=/secrets/public.pem
JWT_ACCESS_EXPIRY=900
JWT_REFRESH_EXPIRY=2592000

# ntfy
NTFY_BASE_URL=http://ntfy:80
NTFY_ACCESS_TOKEN=CHANGEME

# Hosts (used for CORS allowlist)
WEB_HOST=https://timeleaf.local
TAILSCALE_HOST=https://timeleaf.YOURHOSTNAME.ts.net
ADMIN_EMAIL=you@example.com
TAILSCALE_HOSTNAME=YOURHOSTNAME.ts.net
```

## Backup Script (`infrastructure/scripts/backup.sh`)

```bash
#!/usr/bin/env bash
set -euo pipefail
BACKUP_DIR="/backups"
TIMESTAMP=$(date +%Y%m%d_%H%M%S)
FILE="${BACKUP_DIR}/timeleaf_${TIMESTAMP}.sql.gz"

docker compose exec -T postgres pg_dump -U timeleaf timeleaf | gzip > "$FILE"

# Retention: keep last 7 daily, last 4 weekly (Sunday)
find "$BACKUP_DIR" -name "*.sql.gz" -mtime +7 -not -name "*$(date -d 'last sunday' +%Y%m%d)*" -delete
find "$BACKUP_DIR" -name "*.sql.gz" -mtime +28 -delete

echo "Backup complete: $FILE"
```

Run as a scheduled Docker container or cron on host. Mount `/backups` volume.

## Deploy Script (`infrastructure/scripts/deploy.sh`)

```bash
#!/usr/bin/env bash
set -euo pipefail
IMAGE_TAG="${1:?Usage: deploy.sh <sha>}"
# Update image tags in .env or via --build-arg
export BACKEND_IMAGE="ghcr.io/timeleaf/backend:${IMAGE_TAG}"
export WEB_IMAGE="ghcr.io/timeleaf/web:${IMAGE_TAG}"

bash "$(dirname "$0")/backup.sh"                    # backup before deploy
docker compose -f docker-compose.prod.yml pull backend web
docker compose -f docker-compose.prod.yml up -d --no-deps backend web
echo "Deploy complete: $IMAGE_TAG"
```

Rollback: `./deploy.sh {previous-sha}` restores previous image tags.

## GitHub Actions CI/CD

### ci.yml — runs on every PR
```yaml
jobs:
  test:
    runs-on: ubuntu-latest
    services:
      postgres:
        image: postgres:16-alpine
        env: { POSTGRES_PASSWORD: test, POSTGRES_DB: timeleaf_test }
        ports: ['5432:5432']
    steps:
      - uses: actions/checkout@v4
      - uses: pnpm/action-setup@v4
      - run: pnpm install --frozen-lockfile
      - run: pnpm -r run lint
      - run: pnpm -r run test
      - run: pnpm -r run build
```

### deploy.yml — runs on push to `main`
```yaml
jobs:
  build-push:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: docker/login-action@v3
        with: { registry: ghcr.io, username: ${{ github.actor }}, password: ${{ secrets.GITHUB_TOKEN }} }
      - run: docker build -t ghcr.io/timeleaf/backend:${{ github.sha }} packages/backend
      - run: docker build -t ghcr.io/timeleaf/web:${{ github.sha }} apps/web
      - run: docker push ghcr.io/timeleaf/backend:${{ github.sha }}
      - run: docker push ghcr.io/timeleaf/web:${{ github.sha }}

  deploy:
    needs: build-push
    runs-on: ubuntu-latest
    steps:
      - uses: appleboy/ssh-action@v1
        with:
          host: ${{ secrets.DEPLOY_HOST }}
          username: deploy
          key: ${{ secrets.DEPLOY_SSH_KEY }}
          script: /home/deploy/timeleaf/infrastructure/scripts/deploy.sh ${{ github.sha }}
```

> SSH deploy key must have restricted permissions: only `deploy.sh` executable. Never store private key in clear text in repo.

## Uptime Kuma Checks
Configure via Uptime Kuma UI after first start:
- HTTP(s): `https://timeleaf.local/health` — interval 60s, expected 200
- HTTP(s): `http://ntfy:80/v1/health` — interval 60s (internal network)
- TCP: `postgres:5432` — interval 60s
- TCP: Caddy 443 from Tailscale IP

## Phase 4 Acceptance Checklist
- [ ] `docker compose -f docker-compose.prod.yml up -d` starts all services cleanly
- [ ] `https://timeleaf.local` accessible on LAN (Caddy internal TLS trusted on client)
- [ ] `https://timeleaf.{tailscale-hostname}` accessible via Tailscale
- [ ] ntfy push delivered to Android test device
- [ ] Nightly backup cron produces `.sql.gz`; restore test passes against fresh postgres container
- [ ] CI passes on PR (lint + test + build)
- [ ] CD deploys on main merge; deploy completes without downtime
- [ ] Uptime Kuma shows all probes green
- [ ] No `latest` image tags in `docker-compose.prod.yml`
- [ ] All secrets in `.env`; `.env` in `.gitignore`; `.env.example` committed

## Invoke These Skills When Needed
- Writing Dockerfiles → `multi-stage-dockerfile`
- Rollout and rollback plan → `devops-rollout-plan`
- Security hardening review → `security-review`
- Dependabot for dependency updates → `dependabot`
