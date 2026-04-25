---
description: 'Playwright TypeScript E2E test best practices — role-based locators, auto-retrying assertions, test structure, and accessibility-first selectors.'
applyTo: '**'
---
# Playwright TypeScript Best Practices

## Locator Hierarchy (Preferred Order)

Use locators in this priority order — they are more resilient to UI changes and accessible:

1. `getByRole()` — preferred for interactive elements
2. `getByLabel()` — for form inputs
3. `getByText()` — for static content
4. `getByTestId()` — for elements needing explicit test IDs
5. CSS selectors — only as last resort

```typescript
// GOOD — role-based, accessible, resilient
await page.getByRole('button', { name: 'Submit' }).click();
await page.getByLabel('Email address').fill('user@example.com');
await page.getByRole('heading', { name: 'Dashboard' }).waitFor();

// BAD — brittle, breaks on refactoring
await page.locator('.btn-submit').click();
await page.locator('#email').fill('user@example.com');
```

## Assertions — Always `await`, Always Auto-Retrying

**Always use web-first assertions** that auto-retry. Never use `expect(await locator.isVisible())` — that's a snapshot assertion.

```typescript
// GOOD — auto-retrying, waits for condition to be met
await expect(page.getByRole('status')).toHaveText('Saved');
await expect(page.getByRole('button', { name: 'Submit' })).toBeEnabled();
await expect(page).toHaveURL('/dashboard');
await expect(page.getByRole('list')).toHaveCount(5);

// BAD — snapshot assertion, no retry
expect(await page.locator('.alert').isVisible()).toBe(true);
```

## No Hard-Coded Waits

```typescript
// BAD — arbitrary wait, flaky
await page.waitForTimeout(2000);

// GOOD — wait for a specific condition
await page.waitForLoadState('networkidle');
await page.getByRole('progressbar').waitFor({ state: 'detached' });
await expect(page.getByText('Loading...')).toBeHidden();
```

## Test Structure

- **File naming:** `<feature>.spec.ts` — e.g., `auth.spec.ts`, `event-creation.spec.ts`
- **Directory:** `tests/e2e/<feature>/` or `tests/`
- **Grouping:** Use `test.describe()` for logical groupings
- **Setup/teardown:** Use `beforeEach()` / `afterEach()` for common setup
- **Isolation:** Each test should be fully independent — no shared state

```typescript
import { test, expect } from '@playwright/test';

test.describe('Event creation', () => {
  test.beforeEach(async ({ page }) => {
    await page.goto('/');
    await page.getByRole('link', { name: 'Sign in' }).click();
    await page.getByLabel('Email').fill('test@example.com');
    await page.getByLabel('Password').fill('password123');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page).toHaveURL('/dashboard');
  });

  test('should create a new event', async ({ page }) => {
    await test.step('Navigate to create event', async () => {
      await page.getByRole('button', { name: 'New Event' }).click();
      await expect(page.getByRole('dialog', { name: 'Create Event' })).toBeVisible();
    });

    await test.step('Fill in event details', async () => {
      await page.getByLabel('Title').fill('Team Meeting');
      await page.getByLabel('Start date').fill('2026-05-01');
      await page.getByLabel('Start time').fill('10:00');
    });

    await test.step('Submit and verify', async () => {
      await page.getByRole('button', { name: 'Create' }).click();
      await expect(page.getByText('Team Meeting')).toBeVisible();
      await expect(page.getByRole('alert')).toHaveText('Event created successfully');
    });
  });

  test('should show validation errors for empty form', async ({ page }) => {
    await page.getByRole('button', { name: 'New Event' }).click();
    await page.getByRole('button', { name: 'Create' }).click();
    await expect(page.getByText('Title is required')).toBeVisible();
  });
});
```

## Page Object Model (POM) for Complex Flows

Extract repeated interactions into Page Objects for maintainability:

```typescript
// tests/pages/LoginPage.ts
export class LoginPage {
  constructor(private page: Page) {}

  async login(email: string, password: string) {
    await this.page.goto('/login');
    await this.page.getByLabel('Email').fill(email);
    await this.page.getByLabel('Password').fill(password);
    await this.page.getByRole('button', { name: 'Sign in' }).click();
    await expect(this.page).toHaveURL('/dashboard');
  }
}
```

## Accessibility Assertions

```typescript
// Verify semantic structure
await expect(page.getByRole('main')).toMatchAriaSnapshot(`
  - heading "Dashboard" [level=1]
  - navigation "Main":
    - link "Calendar"
    - link "Events"
`);

// Verify list count
await expect(page.getByRole('listitem')).toHaveCount(5);
```

## Configuration Notes (playwright.config.ts)

- Set `baseURL` in config — avoid repeating full URLs in tests
- Use `storageState` for authenticated test fixtures
- Configure retries for CI: `retries: process.env.CI ? 2 : 0`
- Capture screenshots, videos, and traces on failure: `trace: 'on-first-retry'`
- Parallelize with `fullyParallel: true` where tests are independent
