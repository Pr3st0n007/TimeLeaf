---
description: "Best practices for building Next.js (App Router) apps with modern caching, tooling, and server/client boundaries (aligned with Next.js 16.1.1)."
applyTo: "**/*.tsx, **/*.ts, **/*.jsx, **/*.js, **/*.css"
---
# Next.js Best Practices for LLMs (2026)

_Last updated: January 2026 (aligned to Next.js 16.1.1)_

## 1. Project Structure & Organization

- **Use the `app/` directory** (App Router) for all new projects. Prefer it over the legacy `pages/` directory.
- **Top-level folders:** `app/`, `public/`, `lib/`, `components/`, `contexts/`, `styles/`, `hooks/`, `types/`
- **Colocation:** Place files near where they are used.
- **Route Groups:** Use parentheses (e.g., `(admin)`) to group routes without affecting the URL path.
- **Private Folders:** Prefix with `_` (e.g., `_internal`) to opt out of routing.
- **Feature Folders:** For large apps, group by feature (e.g., `app/dashboard/`, `app/auth/`).

## 2. Next.js 16+ App Router Best Practices

### 2.1. Server and Client Component Integration

**Never use `next/dynamic` with `{ ssr: false }` inside a Server Component.**

- Move all client-only logic/UI into a dedicated Client Component (with `'use client'` at the top).
- Import and use that Client Component directly in the Server Component.

```tsx
// Server Component
import DashboardNavbar from "@/components/DashboardNavbar"; // Client Component

export default async function DashboardPage() {
  return (
    <>
      <DashboardNavbar />
      {/* ...server-rendered content... */}
    </>
  );
}
```

### 2.2. Next.js 16+ Async Request APIs

- `cookies()`, `headers()`, and `draftMode()` are **async** in the App Router.
- `params` / `searchParams` may be Promises in Server Components — prefer `await`ing them.
- Accessing request data opts the route into dynamic behavior. Isolate dynamic parts behind `Suspense` boundaries.

## 3. Component Best Practices

- **Server Components** (default): For data fetching, heavy logic, and non-interactive UI.
- **Client Components:** Add `'use client'` at the top. Use for interactivity, state, or browser APIs.
- Use `PascalCase` for component files and exports (e.g., `UserCard.tsx`).
- Use `camelCase` for hooks (e.g., `useUser.ts`).
- Co-locate tests with components (e.g., `UserCard.test.tsx`).

## 4. Naming Conventions

- **Folders:** `kebab-case` (e.g., `user-profile/`)
- **Files:** `PascalCase` for components, `camelCase` for utilities/hooks
- **Variables/Functions:** `camelCase`
- **Types/Interfaces:** `PascalCase`
- **Constants:** `UPPER_SNAKE_CASE`

## 5. API Routes (Route Handlers)

- Place in `app/api/` (e.g., `app/api/users/route.ts`).
- Export async functions named after HTTP verbs (`GET`, `POST`, etc.).
- Use `NextRequest`/`NextResponse` for advanced features.
- **Do not call your own Route Handlers from Server Components** — extract shared logic into `lib/` modules.
- Always validate and sanitize input with `zod` or `yup`.
- Protect sensitive routes using middleware or server-side session checks.

## 6. General Best Practices

- **TypeScript:** Use `strict` mode in `tsconfig.json` for all code.
- **Environment Variables:** Store secrets in `.env.local`. Never commit secrets.
  - `NEXT_PUBLIC_` variables are **inlined at build time** — do not use them for secrets.
- **Security:** Sanitize all user input. Prefer server-side authorization for Server Actions and Route Handlers.
- **Accessibility:** Use semantic HTML and ARIA attributes.
- **Performance:** Use built-in Image and Font optimization. Avoid large client bundles.

## 7. Caching & Revalidation (Next.js 16 Cache Components)

- Enable in `next.config.*` via `cacheComponents: true`.
- Use the **`use cache` directive** to opt a component/function into caching.
- Use `cacheTag(...)` to associate cached results with tags.
- Use `cacheLife(...)` to control cache lifetime.
- Prefer `revalidateTag(tag, 'max')` (stale-while-revalidate) for most cases.
- **Avoid `unstable_cache`** for new code — migrate toward Cache Components.

```typescript
// next.config.ts: { cacheComponents: true }
"use cache";
import { cacheLife } from 'next/cache';

async function getProducts() {
  cacheLife('hours');
  return await db.products.findMany();
}
```

## 8. Tooling Updates (Next.js 16)

- **Turbopack is the default dev bundler.** Configure via `turbopack` field in `next.config.*`.
- **Typed routes are stable** via `typedRoutes` (TypeScript required).
- `serverRuntimeConfig` / `publicRuntimeConfig` are **removed** — use environment variables instead.

## 9. Avoid Unnecessary Example Files

Do not create example/demo files (like `ModalExample.tsx`) in the main codebase unless explicitly requested.

## 10. Always Use the Latest Documentation

For every Next.js related request, search for the most up-to-date documentation using available tools (`resolve_library_id`, `get_library_docs`).
