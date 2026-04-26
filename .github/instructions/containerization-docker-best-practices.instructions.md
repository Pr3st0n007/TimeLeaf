---
applyTo: '**/Dockerfile,**/Dockerfile.*,**/*.dockerfile,**/docker-compose*.yml,**/docker-compose*.yaml,**/compose*.yml,**/compose*.yaml'
description: 'Docker and container best practices for building minimal, secure, and cache-efficient images. Covers multi-stage builds, base image selection, .dockerignore, health checks, and docker-compose service configuration.'
---
# Docker & Containerization Best Practices

## Multi-Stage Builds

**Always use multi-stage builds** to separate build dependencies from the final runtime image. This reduces image size, attack surface, and build cache invalidation.

```dockerfile
# -------- Stage 1: Install dependencies --------
FROM node:22.14.0-alpine3.21 AS deps
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts

# -------- Stage 2: Build --------
FROM node:22.14.0-alpine3.21 AS build
WORKDIR /app
COPY --from=deps /app/node_modules ./node_modules
COPY . .
RUN npm run build

# -------- Stage 3: Production Runtime --------
FROM node:22.14.0-alpine3.21 AS production
WORKDIR /app
ENV NODE_ENV=production

# Create non-root user
RUN addgroup --system --gid 1001 nodejs && \
    adduser --system --uid 1001 nextjs

# Copy only production output
COPY --from=build --chown=nextjs:nodejs /app/.next/standalone ./
COPY --from=build --chown=nextjs:nodejs /app/.next/static ./.next/static
COPY --from=build --chown=nextjs:nodejs /app/public ./public

USER nextjs

EXPOSE 3000
HEALTHCHECK --interval=30s --timeout=10s --start-period=10s --retries=3 \
  CMD wget -qO- http://localhost:3000/health || exit 1

CMD ["node", "server.js"]
```

## Base Image Guidelines

- **Pin exact versions** — never use `latest`, `alpine`, or `node:lts`. Use `node:22.14.0-alpine3.21`.
- **Prefer Alpine** for small footprint. Use `slim` (debian) only when Alpine lacks required system libraries.
- **Prefer distroless** (`gcr.io/distroless/nodejs22-debian12`) for the smallest attack surface in production.
- Update base images regularly and track CVEs.

## Layer Optimization

- **Combine `RUN` commands** with `&&` to reduce layer count. Clean up in the same layer — never in a subsequent one.
- **Order instructions from least-to-most-frequently changed** to maximize cache reuse.
- Copy dependency files (`package.json`, `package-lock.json`) before source code.

```dockerfile
# GOOD — single layer, cleanup in same command
RUN apt-get update && \
    apt-get install -y --no-install-recommends curl=7.88.1-10 && \
    rm -rf /var/lib/apt/lists/*

# BAD — cleanup in separate layer doesn't reduce image size
RUN apt-get update && apt-get install -y curl
RUN rm -rf /var/lib/apt/lists/*
```

## Comprehensive .dockerignore

Create a `.dockerignore` file to prevent unnecessary files from entering the build context:

```dockerignore
.git
.gitignore
.github
.env
.env.*
!.env.example
node_modules
npm-debug.log*
yarn-debug.log*
yarn-error.log*
.next
.nuxt
dist
build
coverage
.nyc_output
*.test.ts
*.test.tsx
*.spec.ts
*.spec.tsx
__tests__
__mocks__
docs
*.md
!README.md
.DS_Store
Thumbs.db
```

## Security

### Non-Root User (Required)

```dockerfile
RUN addgroup --system --gid 1001 appgroup && \
    adduser --system --uid 1001 appuser
USER appuser
```

### No Secrets in Image Layers

```dockerfile
# BAD — secret baked into image layer
RUN curl -H "Authorization: Bearer $SECRET_TOKEN" https://api.example.com/...

# GOOD — use BuildKit secrets (not available in final image)
RUN --mount=type=secret,id=api_token \
    curl -H "Authorization: Bearer $(cat /run/secrets/api_token)" https://api.example.com/...
```

### Read-Only Filesystem (where applicable)

```yaml
# docker-compose.yml
security_opt:
  - no-new-privileges:true
read_only: true
tmpfs:
  - /tmp
  - /app/tmp
```

## HEALTHCHECK

Always define a `HEALTHCHECK` so Docker and orchestrators know when a container is ready:

```dockerfile
HEALTHCHECK --interval=30s --timeout=10s --start-period=30s --retries=3 \
  CMD curl -f http://localhost:3000/health || exit 1
```

## Docker Compose Best Practices

```yaml
services:
  api:
    image: myapp:${IMAGE_TAG:-latest}
    build:
      context: .
      dockerfile: Dockerfile
      target: production
    restart: unless-stopped
    environment:
      NODE_ENV: production
      DATABASE_URL: ${DATABASE_URL}  # From .env file or env var
    ports:
      - "127.0.0.1:3000:3000"  # Bind to localhost only
    networks:
      - backend
    depends_on:
      db:
        condition: service_healthy
    deploy:
      resources:
        limits:
          cpus: '0.5'
          memory: 512M
        reservations:
          cpus: '0.25'
          memory: 256M
    security_opt:
      - no-new-privileges:true
    healthcheck:
      test: ["CMD", "wget", "-qO-", "http://localhost:3000/health"]
      interval: 30s
      timeout: 10s
      retries: 3
      start_period: 30s

  db:
    image: postgres:17.2-alpine3.21
    restart: unless-stopped
    environment:
      POSTGRES_PASSWORD_FILE: /run/secrets/db_password
    volumes:
      - postgres_data:/var/lib/postgresql/data
      - ./init.sql:/docker-entrypoint-initdb.d/init.sql:ro
    networks:
      - backend
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U ${POSTGRES_USER:-postgres}"]
      interval: 10s
      timeout: 5s
      retries: 5

volumes:
  postgres_data:

networks:
  backend:
    driver: bridge
```

## Checklist

- [ ] Multi-stage build with distinct deps/build/runtime stages
- [ ] Exact pinned base image version (no `latest`)
- [ ] Comprehensive `.dockerignore` present
- [ ] Dependency files copied before source code
- [ ] `RUN` commands combined with `&&`, cleanup in same layer
- [ ] Non-root `USER` in production stage
- [ ] `HEALTHCHECK` instruction defined
- [ ] No secrets in Dockerfile or image layers (use BuildKit secrets or runtime env)
- [ ] `docker-compose.yml`: ports bound to `127.0.0.1` for local-only services
- [ ] Resource limits defined in compose for production
- [ ] `no-new-privileges:true` security option set
