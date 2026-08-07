FROM node:22-alpine AS builder
WORKDIR /app
RUN npm install -g pnpm
COPY pnpm-workspace.yaml package.json pnpm-lock.yaml* ./
COPY tsconfig.base.json ./
COPY packages/shared/package.json ./packages/shared/
COPY packages/backend/package.json ./packages/backend/
RUN pnpm install --frozen-lockfile
COPY packages/shared ./packages/shared
COPY packages/backend ./packages/backend
RUN pnpm --filter @timeleaf/shared build
RUN pnpm --filter @timeleaf/backend build

FROM node:22-alpine AS runtime
WORKDIR /app
RUN npm install -g pnpm
COPY --from=builder /app/packages/shared/dist ./packages/shared/dist
COPY --from=builder /app/packages/shared/package.json ./packages/shared/
COPY --from=builder /app/packages/shared/node_modules ./packages/shared/node_modules
COPY --from=builder /app/packages/backend/dist ./packages/backend/dist
COPY --from=builder /app/packages/backend/package.json ./packages/backend/
COPY --from=builder /app/packages/backend/node_modules ./packages/backend/node_modules
COPY --from=builder /app/node_modules ./node_modules
COPY infrastructure/postgres/init.sql ./infrastructure/postgres/init.sql
EXPOSE 3000
CMD ["node", "packages/backend/dist/server.js"]
