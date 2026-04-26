---
applyTo: '**'
description: 'Comprehensive web performance standards based on Core Web Vitals (LCP, INP, CLS), covering loading, rendering, JavaScript runtime, and bundle optimization for Next.js and React applications.'
---
# Performance Optimization Standards

## Core Web Vitals Targets (2026)

| Metric | Good | Needs Improvement | Poor |
|--------|------|-------------------|------|
| LCP (Largest Contentful Paint) | < 2.5 s | 2.5–4.0 s | > 4.0 s |
| INP (Interaction to Next Paint) | < 200 ms | 200–500 ms | > 500 ms |
| CLS (Cumulative Layout Shift) | < 0.1 | 0.1–0.25 | > 0.25 |
| FCP (First Contentful Paint) | < 1.8 s | 1.8–3.0 s | > 3.0 s |
| TTFB (Time to First Byte) | < 800 ms | 800–1800 ms | > 1800 ms |

---

## Loading Performance

### Anti-Pattern: Render-Blocking CSS

```html
<!-- BAD — blocks rendering -->
<link rel="stylesheet" href="/styles/all.css">

<!-- GOOD — inline critical CSS, async the rest -->
<style>/* critical path CSS here */</style>
<link rel="preload" as="style" href="/styles/non-critical.css" onload="this.rel='stylesheet'">
```

### Anti-Pattern: Missing LCP Preload

```html
<!-- BAD — LCP image discovered late -->
<img src="/hero.webp" alt="Hero">

<!-- GOOD — preload LCP image -->
<link rel="preload" as="image" href="/hero.webp" fetchpriority="high">
```

### Anti-Pattern: Client-Side Data Fetching (when server-side is available)

```typescript
// BAD — data arrives after HTML, causes layout shift
const Component = () => {
  const [data, setData] = useState(null);
  useEffect(() => { fetch('/api/data').then(r => r.json()).then(setData); }, []);
  return data ? <List items={data} /> : <Spinner />;
};

// GOOD — server component, data arrives with HTML
async function Component() {
  const data = await db.items.findMany();
  return <List items={data} />;
}
```

---

## Rendering Performance

### Push `"use client"` to Leaf Components

Minimize Client Component surface area — only mark components that need interactivity/browser APIs as `"use client"`:

```typescript
// GOOD — only the interactive counter is a Client Component
// ParentPage.tsx (Server Component)
import Counter from './Counter'; // Client Component

export default async function ParentPage() {
  const data = await fetchData();
  return (
    <div>
      <h1>{data.title}</h1>
      <Counter initialCount={data.count} />  {/* small client island */}
    </div>
  );
}
```

### Suspense Boundaries

Wrap async Server Components with `<Suspense>` to avoid blocking the entire page:

```typescript
import { Suspense } from 'react';
import { Skeleton } from '@/components/Skeleton';

export default function Page() {
  return (
    <div>
      <StaticHeader />
      <Suspense fallback={<Skeleton lines={5} />}>
        <SlowDataComponent />
      </Suspense>
    </div>
  );
}
```

### List Virtualization for Large Lists (> 100 items)

```typescript
// GOOD — only render visible items
import { useVirtualizer } from '@tanstack/react-virtual';

function EventList({ events }: { events: Event[] }) {
  const parentRef = useRef<HTMLDivElement>(null);
  const rowVirtualizer = useVirtualizer({
    count: events.length,
    getScrollElement: () => parentRef.current,
    estimateSize: () => 64,
  });

  return (
    <div ref={parentRef} style={{ height: '600px', overflow: 'auto' }}>
      <div style={{ height: rowVirtualizer.getTotalSize() }}>
        {rowVirtualizer.getVirtualItems().map(virtualRow => (
          <div key={virtualRow.key} style={{ transform: `translateY(${virtualRow.start}px)` }}>
            <EventRow event={events[virtualRow.index]} />
          </div>
        ))}
      </div>
    </div>
  );
}
```

---

## JavaScript Runtime Performance

### Yield to Browser in Long Event Handlers

```typescript
// BAD — blocks main thread for entire duration
function processLargeDataset(items: Item[]) {
  return items.map(item => expensiveOperation(item));
}

// GOOD — yields control every 100 items
async function processLargeDataset(items: Item[]) {
  const results: Result[] = [];
  for (let i = 0; i < items.length; i++) {
    results.push(expensiveOperation(items[i]));
    if (i % 100 === 0) {
      await new Promise(resolve => setTimeout(resolve, 0)); // yield
    }
  }
  return results;
}
```

### Batch DOM Reads/Writes (Avoid Layout Thrashing)

```typescript
// BAD — alternating reads/writes forces repeated layout recalculations
elements.forEach(el => {
  const height = el.offsetHeight;        // read → triggers layout
  el.style.height = `${height * 2}px`;  // write → invalidates layout
});

// GOOD — batch all reads, then all writes
const heights = elements.map(el => el.offsetHeight); // all reads
elements.forEach((el, i) => {
  el.style.height = `${heights[i] * 2}px`;            // all writes
});
```

---

## Bundle Optimization

### Avoid Barrel File Imports

```typescript
// BAD — imports entire barrel, pulls in unused code
import { Button, Modal, Toast, DatePicker } from '@/components';

// GOOD — direct imports, tree-shakeable
import { Button } from '@/components/Button';
import { Modal } from '@/components/Modal';
```

### Route-Level Code Splitting

```typescript
// GOOD — lazy-load heavy routes
const AdminDashboard = React.lazy(() => import('./AdminDashboard'));

function App() {
  return (
    <Suspense fallback={<PageSkeleton />}>
      <Routes>
        <Route path="/admin" element={<AdminDashboard />} />
      </Routes>
    </Suspense>
  );
}
```

---

## Next.js Specific

### Image Optimization

```typescript
// GOOD — next/image handles WebP conversion, lazy loading, size optimization
import Image from 'next/image';

<Image
  src="/hero.jpg"
  alt="Hero"
  width={1200}
  height={630}
  priority  // add for LCP images
  sizes="(max-width: 768px) 100vw, 1200px"
/>
```

### Font Optimization

```typescript
// GOOD — next/font prevents CLS from font loading
import { Inter } from 'next/font/google';
const inter = Inter({ subsets: ['latin'], display: 'swap' });
```

### Server Component Data Fetching (Avoid Client Waterfalls)

```typescript
// GOOD — parallel fetching in Server Component
async function DashboardPage() {
  const [events, tasks, stats] = await Promise.all([
    fetchEvents(),
    fetchTasks(),
    fetchStats(),
  ]);
  return <Dashboard events={events} tasks={tasks} stats={stats} />;
}
```

---

## Performance Checklist

- [ ] LCP < 2.5 s, INP < 200 ms, CLS < 0.1 measured in production
- [ ] LCP image has `fetchpriority="high"` or `next/image priority`
- [ ] Critical CSS inlined; non-critical CSS loaded async
- [ ] `"use client"` only at leaf level — Server Components as default
- [ ] `<Suspense>` boundaries around async Server Components
- [ ] Lists > 100 items virtualized (TanStack Virtual / react-window)
- [ ] Direct imports instead of barrel files in performance-sensitive paths
- [ ] Route-level code splitting with `React.lazy` for heavy routes
- [ ] `next/image` for all images, `next/font` for all custom fonts
- [ ] Server-side data fetching with `Promise.all` for parallel requests
- [ ] `scheduler.yield()` or `setTimeout(0)` in long synchronous loops
- [ ] DOM reads batched before writes to prevent layout thrashing
- [ ] Bundle analyzer run: `ANALYZE=true npm run build`
