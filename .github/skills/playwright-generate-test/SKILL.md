---
name: playwright-generate-test
description: "Generate a complete, passing Playwright E2E test by navigating the live app, inspecting the real DOM, and using only verified locators. Uses Playwright MCP to interact with the browser before writing code. Triggers on: generate playwright test, write e2e test, create playwright test for, test this user flow with playwright."
argument-hint: "[describe the user scenario to test, e.g. 'user logs in, creates an event, and sees it on the calendar']"
---

# Playwright Test Generator

Generate a complete, verified Playwright test for the following scenario:

```
${selection}
```

---

## CRITICAL RULE: Do Not Generate Code Prematurely

**Do NOT write the test file until you have**:
1. Navigated to the relevant page in the browser (via Playwright MCP)
2. Inspected the real DOM structure
3. Verified all locators against actual elements
4. Mapped the complete interaction flow

Generating tests from assumptions leads to failing locators and brittle tests.

---

## Step-by-Step Workflow

### Step 1: Navigate to the Starting Page

```
[Use Playwright MCP: navigate to the feature's starting URL]
```

Capture:
- Current URL
- Page title
- Visible interactive elements (buttons, links, forms)

### Step 2: Inspect the DOM Structure

```
[Use Playwright MCP: inspect key elements]
```

For each interactive element needed in the test, capture:
- **Role:** button / link / textbox / checkbox / combobox / dialog / etc.
- **Accessible name:** the label or text visible to screen readers
- **Test ID:** `data-testid` attribute if present
- **Position:** where in the hierarchy it appears

Prefer this locator order:
1. `getByRole('button', { name: 'Create Event' })`
2. `getByLabel('Event Title')`
3. `getByText('Save')`
4. `getByTestId('event-form')`

### Step 3: Identify the Complete Interaction Flow

Map each step in the scenario:

| Step | Action | Element | Expected Outcome |
|------|--------|---------|-----------------|
| 1 | `click` | New Event button | Dialog opens |
| 2 | `fill` | Title input | Value entered |
| 3 | `click` | Create button | Dialog closes, event appears |

### Step 4: Identify Assertions

For each expected outcome, identify the web-first assertion:

```typescript
// Page navigation
await expect(page).toHaveURL('/dashboard');

// Element visibility
await expect(page.getByRole('dialog', { name: 'Create Event' })).toBeVisible();

// Text content
await expect(page.getByRole('alert')).toHaveText('Event created successfully');

// Element count
await expect(page.getByRole('listitem')).toHaveCount(5);

// Snapshot of aria structure
await expect(page.getByRole('main')).toMatchAriaSnapshot(`
  - heading "Team Meeting" [level=2]
`);
```

**Never use snapshot assertions:**
```typescript
// BAD — no retry
expect(await element.isVisible()).toBe(true);
```

### Step 5: Generate the Test

Only after completing Steps 1–4, write the test:

```typescript
import { test, expect } from '@playwright/test';

test.describe('Event creation', () => {
  test.beforeEach(async ({ page }) => {
    // Authentication setup
    await page.goto('/login');
    await page.getByLabel('Email').fill(process.env.TEST_USER_EMAIL ?? 'test@example.com');
    await page.getByLabel('Password').fill(process.env.TEST_USER_PASSWORD ?? 'testpassword');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page).toHaveURL('/dashboard');
  });

  test('should create a new event and display it on the calendar', async ({ page }) => {
    await test.step('Open create event dialog', async () => {
      await page.getByRole('button', { name: 'New Event' }).click();
      await expect(page.getByRole('dialog', { name: 'Create Event' })).toBeVisible();
    });

    await test.step('Fill in event details', async () => {
      await page.getByLabel('Title').fill('Team Planning Meeting');
      await page.getByLabel('Start date').fill('2026-05-15');
      await page.getByLabel('Start time').fill('10:00');
      await page.getByLabel('End time').fill('11:00');
    });

    await test.step('Submit and verify creation', async () => {
      await page.getByRole('button', { name: 'Create' }).click();
      await expect(page.getByRole('dialog')).toBeHidden();
      await expect(page.getByText('Team Planning Meeting')).toBeVisible();
      await expect(page.getByRole('status')).toHaveText('Event created successfully');
    });
  });
});
```

### Step 6: Save the Test File

Save to `tests/e2e/<feature>.spec.ts` following the project convention.

### Step 7: Execute and Iterate

```
[Use Playwright MCP: run the test]
```

If the test fails:
1. Identify the failing step
2. Re-inspect the element in the browser
3. Update the locator or assertion
4. Re-run until passing

**Iterate until the test passes** — do not deliver a test that hasn't been verified against the running application.

---

## Common Locator Reference

```typescript
// Buttons
page.getByRole('button', { name: 'Save' })
page.getByRole('button', { name: /delete/i })  // case-insensitive regex

// Form inputs
page.getByLabel('Email address')
page.getByPlaceholder('Enter your email')

// Navigation
page.getByRole('link', { name: 'Dashboard' })
page.getByRole('navigation').getByRole('link', { name: 'Settings' })

// Dialogs / Modals
page.getByRole('dialog', { name: 'Confirm Delete' })
page.getByRole('alertdialog')

// Tables
page.getByRole('row', { name: 'Team Meeting' })
page.getByRole('cell', { name: 'Active' })

// Lists
page.getByRole('list').getByRole('listitem').nth(0)

// Scoped locators (within a parent)
page.getByRole('article', { name: 'Event Card' }).getByRole('button', { name: 'Edit' })
```
