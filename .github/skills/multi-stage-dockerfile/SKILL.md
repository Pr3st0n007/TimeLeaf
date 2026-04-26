---
name: multi-stage-dockerfile
description: "Create optimized multi-stage Dockerfiles for any language or framework. Produces minimal, secure, cache-efficient images with non-root user, health checks, and proper layer ordering. Triggers on: create Dockerfile, write Dockerfile, Docker image, containerize my app, multi-stage build."
argument-hint: "[describe your application: language, framework, build command, port, and runtime requirements]"
---

# Multi-Stage Dockerfile Generator

Create an optimized multi-stage Dockerfile for:

```
${selection}
```

---

## Design Principles

1. **Multi-stage build** — separate stages for dependencies, build, and runtime
2. **Exact version tags** — never `latest`, always `node:22.14.0-alpine3.21`
3. **Minimal runtime image** — distroless or Alpine; no build tools in final image
4. **Layer cache optimization** — copy dependency files before source code
5. **Non-root user** — always run as non-root in production stage
6. **Health check** — required for orchestrator readiness detection
7. **No secrets in layers** — use BuildKit secrets or runtime env vars
8. **`NODE_ENV=production`** — prevents dev dependency installation

---

## Node.js / Next.js Template

```dockerfile
# -------- Stage 1: Install dependencies --------
FROM node:22.14.0-alpine3.21 AS deps
WORKDIR /app

# Copy only dependency files first (cache layer)
COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts --frozen-lockfile

# -------- Stage 2: Build --------
FROM node:22.14.0-alpine3.21 AS build
WORKDIR /app
ENV NODE_ENV=production

COPY --from=deps /app/node_modules ./node_modules
COPY . .
RUN npm run build

# -------- Stage 3: Production Runtime --------
FROM node:22.14.0-alpine3.21 AS production
WORKDIR /app
ENV NODE_ENV=production PORT=3000

# Non-root user
RUN addgroup --system --gid 1001 nodejs && \
    adduser  --system --uid 1001 nextjs

# Copy only production output (Next.js standalone mode)
COPY --from=build --chown=nextjs:nodejs /app/.next/standalone ./
COPY --from=build --chown=nextjs:nodejs /app/.next/static ./.next/static
COPY --from=build --chown=nextjs:nodejs /app/public         ./public

USER nextjs
EXPOSE 3000

HEALTHCHECK --interval=30s --timeout=10s --start-period=15s --retries=3 \
  CMD wget -qO- http://localhost:3000/api/health || exit 1

CMD ["node", "server.js"]
```

## Node.js / Fastify API Template

```dockerfile
# -------- Stage 1: Dependencies --------
FROM node:22.14.0-alpine3.21 AS deps
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts --omit=dev --frozen-lockfile

# -------- Stage 2: Build --------
FROM node:22.14.0-alpine3.21 AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --ignore-scripts --frozen-lockfile
COPY . .
RUN npm run build  # e.g. tsc --project tsconfig.json

# -------- Stage 3: Production --------
FROM node:22.14.0-alpine3.21 AS production
WORKDIR /app
ENV NODE_ENV=production PORT=8080

RUN addgroup --system --gid 1001 appgroup && \
    adduser  --system --uid 1001 appuser

COPY --from=deps  --chown=appuser:appgroup /app/node_modules ./node_modules
COPY --from=build --chown=appuser:appgroup /app/dist         ./dist
COPY --from=build --chown=appuser:appgroup /app/package.json ./package.json

USER appuser
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=10s --start-period=10s --retries=3 \
  CMD wget -qO- http://localhost:8080/health || exit 1

CMD ["node", "dist/server.js"]
```

## PostgreSQL Migration Runner (Flyway)

```dockerfile
FROM flyway/flyway:10.20-alpine AS migrations
COPY db/migrations /flyway/sql
CMD ["migrate"]
```

## General Rules Applied

| Rule | Why |
|------|-----|
| `COPY package*.json ./` before `COPY . .` | Cache deps layer separately from source |
| `RUN npm ci` not `npm install` | Reproducible, uses lockfile exactly |
| `--omit=dev` in production stage | Excludes devDependencies from runtime |
| `addgroup && adduser` | Non-root execution in container |
| `COPY --chown=user:group` | Files owned by non-root user |
| `HEALTHCHECK` | Required for Docker/K8s readiness |
| `EXPOSE` | Documents port (doesn't publish it) |
| Exact image versions | Reproducible builds, no surprise upgrades |

## .dockerignore (Generate Alongside)

```dockerignore
.git
.gitignore
.github
.env
.env.*
!.env.example
node_modules
npm-debug.log*
.next
dist
build
coverage
*.test.ts
*.test.tsx
*.spec.ts
*.spec.tsx
__tests__
docs
README.md
.DS_Store
```

## BuildKit Secret for Private Registries

```dockerfile
# If build needs a private npm token
RUN --mount=type=secret,id=npm_token \
    echo "//registry.npmjs.org/:_authToken=$(cat /run/secrets/npm_token)" > ~/.npmrc && \
    npm ci --ignore-scripts && \
    rm ~/.npmrc
```

Build with:
```bash
DOCKER_BUILDKIT=1 docker build --secret id=npm_token,env=NPM_TOKEN .
```
