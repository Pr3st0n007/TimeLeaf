FROM --platform=$BUILDPLATFORM node:22-alpine AS deps
WORKDIR /app
RUN npm install -g pnpm
COPY pnpm-workspace.yaml package.json pnpm-lock.yaml* ./
COPY tsconfig.base.json ./
COPY packages/shared/package.json ./packages/shared/
COPY packages/backend/package.json ./packages/backend/
COPY apps/web/package.json ./apps/web/
RUN pnpm install --frozen-lockfile

FROM --platform=$BUILDPLATFORM node:22-alpine AS builder
WORKDIR /app
RUN npm install -g pnpm
COPY --from=deps /app/node_modules ./node_modules
COPY --from=deps /app/packages/shared/node_modules ./packages/shared/node_modules
COPY --from=deps /app/packages/backend/node_modules ./packages/backend/node_modules
COPY --from=deps /app/apps/web/node_modules ./apps/web/node_modules
COPY pnpm-workspace.yaml package.json pnpm-lock.yaml* ./
COPY tsconfig.base.json ./
COPY packages/shared ./packages/shared
COPY packages/backend ./packages/backend
COPY apps/web ./apps/web
RUN mkdir -p /app/apps/web/public
RUN pnpm --filter @timeleaf/shared build
ARG BACKEND_URL=http://backend:3000
ENV BACKEND_URL=${BACKEND_URL}
ARG NEXT_PUBLIC_API_URL
ENV NEXT_PUBLIC_API_URL=${NEXT_PUBLIC_API_URL}
RUN pnpm --filter @timeleaf/web build

FROM node:22-alpine AS runtime
WORKDIR /app
COPY --from=builder --chown=node:node /app/apps/web/.next-build/standalone ./
COPY --from=builder --chown=node:node /app/apps/web/.next-build/static ./apps/web/.next-build/static
COPY --from=builder --chown=node:node /app/apps/web/public ./apps/web/public
USER node
EXPOSE 3001
ENV PORT=3001
ENV HOSTNAME=0.0.0.0
CMD ["node", "apps/web/server.js"]
