import { test, expect, type APIRequestContext, type Page } from '@playwright/test';

// Unique test user – timestamp prevents collisions on repeated runs
const TS = Date.now();
const API_BASE_URL = process.env['PLAYWRIGHT_API_URL'] ?? 'http://localhost:3000';
const USER = {
  username: `qa_${TS}`,
  name: `QA Tester ${TS}`,
  email: `qa_${TS}@timeleaf.test`,
  password: 'TestPass123!',
};

type TestUser = typeof USER;

// ──────────────────────────────────────────────────────────────────────────────
// Helper: wait for navigation to a specific path
// ──────────────────────────────────────────────────────────────────────────────
async function waitForPath(page: Page, path: string) {
  await page.waitForURL((url) => url.pathname.startsWith(path), { timeout: 15_000 });
}

async function ensureUserExists(request: APIRequestContext, user: TestUser) {
  const response = await request.post(`${API_BASE_URL}/api/v1/auth/register`, {
    data: {
      username: user.username,
      display_name: user.name,
      email: user.email,
      password: user.password,
    },
  });

  if (response.status() === 201 || response.status() === 409) {
    return;
  }

  throw new Error(`Failed to ensure test user exists: ${response.status()} ${await response.text()}`);
}

// ──────────────────────────────────────────────────────────────────────────────
// Helper: fill login form (labels have no htmlFor – use name attr selectors)
// ──────────────────────────────────────────────────────────────────────────────
async function loginAs(page: Page, username: string, password: string) {
  await page.goto('/login');
  await page.locator('input[name="username"]').fill(username);
  await page.locator('input[name="password"]').fill(password);
  await page.getByRole('button', { name: /Sign In/i }).click();
  await waitForPath(page, '/calendar');
}

// ──────────────────────────────────────────────────────────────────────────────
// Helper: open the profile dropdown in the top nav
// ──────────────────────────────────────────────────────────────────────────────
async function openProfileDropdown(page: Page) {
  // The avatar button wraps a .rounded-full div; click the parent button
  await page.locator('button:has(.rounded-full)').click();
  await page.waitForTimeout(300);
}

// ──────────────────────────────────────────────────────────────────────────────
// FLOW 1: Unauthenticated pages
// ──────────────────────────────────────────────────────────────────────────────
test.describe('Authentication Flow', () => {
  test('1 – Login page loads', async ({ page }) => {
    await page.goto('/');
    await waitForPath(page, '/login');
    await expect(page.getByRole('heading', { name: /Sign in to TimeLeaf/i })).toBeVisible();
    await expect(page.locator('input[name="username"]')).toBeVisible();
    await expect(page.locator('input[name="password"]')).toBeVisible();
    await expect(page.getByRole('button', { name: /Sign In/i })).toBeVisible();
    await expect(page.getByRole('link', { name: /Register/i })).toBeVisible();
    await page.screenshot({ path: 'test-results/screenshots/01-login-page.png' });
  });

  test('2 – Registration page loads correctly', async ({ page }) => {
    await page.goto('/register');
    await expect(page.getByRole('heading', { name: /Create your account/i })).toBeVisible();
    await expect(page.locator('input[name="username"]')).toBeVisible();
    await expect(page.locator('input[name="display_name"]')).toBeVisible();
    await expect(page.locator('input[name="email"]')).toBeVisible();
    await expect(page.locator('input[name="password"]')).toBeVisible();
    await expect(page.getByRole('button', { name: /Register/i })).toBeVisible();
    await page.screenshot({ path: 'test-results/screenshots/02-register-page.png' });
  });

  test('3 – Can register new user', async ({ page }) => {
    await page.goto('/register');
    await page.locator('input[name="username"]').fill(USER.username);
    await page.locator('input[name="display_name"]').fill(USER.name);
    await page.locator('input[name="email"]').fill(USER.email);
    await page.locator('input[name="password"]').fill(USER.password);
    await page.screenshot({ path: 'test-results/screenshots/03-register-filled.png' });
    await page.getByRole('button', { name: /Register/i }).click();
    // Should redirect to /calendar on success
    await waitForPath(page, '/calendar');
    await page.screenshot({ path: 'test-results/screenshots/03-after-register.png' });
    // Verify we are on calendar page and the app shell is shown
    await expect(page.getByRole('link', { name: /TimeLeaf/i })).toBeVisible();
  });

  test('4 – Can login with credentials', async ({ page }) => {
    await ensureUserExists(page.request, USER);
    await loginAs(page, USER.username, USER.password);
    await page.screenshot({ path: 'test-results/screenshots/04-after-login.png' });
    await expect(page.getByRole('link', { name: /TimeLeaf/i })).toBeVisible();
  });

  test('5 – Login fails with wrong password', async ({ page }) => {
    await ensureUserExists(page.request, USER);
    await page.goto('/login');
    await page.locator('input[name="username"]').fill(USER.username);
    await page.locator('input[name="password"]').fill('WrongPassword!');
    await page.getByRole('button', { name: /Sign In/i }).click();
    // Should stay on login page
    await page.waitForTimeout(2000);
    await expect(page.url()).toContain('/login');
    await page.screenshot({ path: 'test-results/screenshots/05-login-failed.png' });
  });
});

// ──────────────────────────────────────────────────────────────────────────────
// Shared fixture: log in before each test in this describe block
// ──────────────────────────────────────────────────────────────────────────────
test.describe('Authenticated User Features', () => {
  test.beforeEach(async ({ page, request }) => {
    await ensureUserExists(request, USER);
    await loginAs(page, USER.username, USER.password);
  });

  // ────────────────────────────────────────────────────────────────────────────
  // Navigation
  // ────────────────────────────────────────────────────────────────────────────
  test('Navigation menu is visible', async ({ page }) => {
    await expect(page.getByRole('link', { name: /Calendar/i }).first()).toBeVisible();
    await expect(page.getByRole('link', { name: /Tasks/i })).toBeVisible();
    await page.screenshot({ path: 'test-results/screenshots/06-nav-visible.png' });
  });

  // ────────────────────────────────────────────────────────────────────────────
  // Calendar
  // ────────────────────────────────────────────────────────────────────────────
  test('Calendar shows after login', async ({ page }) => {
    await expect(page.getByRole('heading', { name: /Calendar/i })).toBeVisible();
    // FullCalendar renders navigation buttons (today/prev/next)
    await expect(page.locator('.fc')).toBeVisible({ timeout: 10_000 });
    await page.screenshot({ path: 'test-results/screenshots/07-calendar-view.png' });
  });

  test('Can navigate to next/previous month on calendar', async ({ page }) => {
    const todayButton = page.locator('.fc-today-button');

    // Move away from the current month so the today button becomes enabled.
    await page.locator('.fc-prev-button').click();
    await page.waitForTimeout(500);
    await page.screenshot({ path: 'test-results/screenshots/08-calendar-prev-month.png' });

    await expect(todayButton).toBeEnabled();
    await todayButton.click();
    await page.waitForTimeout(500);
    await page.screenshot({ path: 'test-results/screenshots/10-calendar-today.png' });
  });

  test('Can switch calendar view (week/day)', async ({ page }) => {
    // Try week view button if present
    const weekBtn = page.locator('.fc-timeGridWeek-button');
    if (await weekBtn.isVisible()) {
      await weekBtn.click();
      await page.screenshot({ path: 'test-results/screenshots/11-calendar-week-view.png' });
    }
    const dayBtn = page.locator('.fc-timeGridDay-button');
    if (await dayBtn.isVisible()) {
      await dayBtn.click();
      await page.screenshot({ path: 'test-results/screenshots/12-calendar-day-view.png' });
    }
    // Back to month
    const monthBtn = page.locator('.fc-dayGridMonth-button');
    if (await monthBtn.isVisible()) {
      await monthBtn.click();
      await page.screenshot({ path: 'test-results/screenshots/13-calendar-month-view.png' });
    }
  });

  // ────────────────────────────────────────────────────────────────────────────
  // Tasks
  // ────────────────────────────────────────────────────────────────────────────
  test('Can navigate to tasks page', async ({ page }) => {
    await page.getByRole('link', { name: /Tasks/i }).click();
    await waitForPath(page, '/tasks');
    await expect(page.getByRole('heading', { name: /Tasks/i })).toBeVisible();
    // Kanban columns
    await expect(page.getByText(/open/i).first()).toBeVisible();
    await expect(page.getByText(/in progress/i).first()).toBeVisible();
    await expect(page.getByText(/done/i).first()).toBeVisible();
    await page.screenshot({ path: 'test-results/screenshots/14-tasks-page.png' });
  });

  test('Can open new task dialog', async ({ page }) => {
    await page.goto('/tasks');
    // "+" button in the "open" column header
    await page.getByTitle('New task').click();
    // Dialog: fixed overlay div containing "New task" heading
    await expect(page.locator('div.fixed').filter({ hasText: 'New task' })).toBeVisible({ timeout: 5_000 });
    await page.screenshot({ path: 'test-results/screenshots/15-new-task-dialog.png' });
    // Close by pressing Escape (dialog registers keydown on window)
    await page.keyboard.press('Escape');
    await page.waitForTimeout(300);
  });

  test('Can create a new task', async ({ page }) => {
    await page.goto('/tasks');
    await page.getByTitle('New task').click();
    const dialog = page.locator('div.fixed').filter({ hasText: 'New task' });
    await dialog.locator('input[placeholder="Task title"]').fill('My E2E Test Task');
    await dialog.locator('textarea').fill('Created by Playwright QA').catch(() => {});
    await page.screenshot({ path: 'test-results/screenshots/16-task-form-filled.png' });
    await dialog.getByRole('button', { name: /Create/i }).click();
    await page.waitForTimeout(1500);
    await page.screenshot({ path: 'test-results/screenshots/17-task-created.png' });
    await expect(page.getByText('My E2E Test Task')).toBeVisible({ timeout: 8_000 });
  });

  // ────────────────────────────────────────────────────────────────────────────
  // Settings
  // ────────────────────────────────────────────────────────────────────────────
  test('Can navigate to settings page', async ({ page }) => {
    await openProfileDropdown(page);
    await page.getByRole('link', { name: /Profile & Settings/i }).click();
    await waitForPath(page, '/settings');
    await expect(page.getByRole('heading', { name: /settings/i })).toBeVisible();
    await expect(page.getByRole('heading', { name: /^Profile$/i })).toBeVisible();
    await page.screenshot({ path: 'test-results/screenshots/18-settings-page.png' });
  });

  test('Can update profile display name in settings', async ({ page }) => {
    await page.goto('/settings');
    const newName = `QA User ${TS}`;
    // Display name input is the third input (username and email are read-only)
    const nameInput = page.locator('input').nth(2);
    await nameInput.clear();
    await nameInput.fill(newName);
    await page.getByRole('button', { name: /Save profile/i }).click();
    await expect(page.getByText(/Profile updated/i)).toBeVisible({ timeout: 5_000 });
    await page.screenshot({ path: 'test-results/screenshots/19-profile-updated.png' });
  });

  test('Can change date and time format preferences', async ({ page }) => {
    await page.goto('/settings');
    await page.getByLabel('Date format').selectOption('eu_dot');
    await page.getByLabel('Time format').selectOption('h24');
    await page.getByLabel('Week starts on').selectOption('1');
    // Live preview should reflect the chosen date format (DD.MM.YYYY).
    await expect(page.getByText(/Preview: \d{2}\.\d{2}\.\d{4}/)).toBeVisible();
    await page.getByRole('button', { name: /Save profile/i }).click();
    await expect(page.getByText(/Profile updated/i)).toBeVisible({ timeout: 5_000 });

    // Reload and verify persisted
    await page.reload();
    await expect(page.getByLabel('Date format')).toHaveValue('eu_dot');
    await expect(page.getByLabel('Time format')).toHaveValue('h24');
    await expect(page.getByLabel('Week starts on')).toHaveValue('1');
    await page.screenshot({ path: 'test-results/screenshots/19b-format-prefs.png' });
  });

  // ────────────────────────────────────────────────────────────────────────────
  // Notifications
  // ────────────────────────────────────────────────────────────────────────────
  test('Notification bell is visible and clickable', async ({ page }) => {
    // Bell button has aria-label="Notifications"
    const bell = page.getByRole('button', { name: /Notifications/i });
    await expect(bell).toBeVisible();
    await bell.click();
    await page.waitForTimeout(400);
    await page.screenshot({ path: 'test-results/screenshots/20-notifications-open.png' });
    // Close by pressing Escape
    await page.keyboard.press('Escape');
  });

  // ────────────────────────────────────────────────────────────────────────────
  // Logout
  // ────────────────────────────────────────────────────────────────────────────
  test('Can logout', async ({ page }) => {
    await openProfileDropdown(page);
    await page.screenshot({ path: 'test-results/screenshots/21-profile-dropdown.png' });
    await page.getByRole('button', { name: /Sign out/i }).click();
    await waitForPath(page, '/login');
    await page.screenshot({ path: 'test-results/screenshots/22-after-logout.png' });
    await expect(page.getByRole('heading', { name: /Sign in to TimeLeaf/i })).toBeVisible();
  });

  // ────────────────────────────────────────────────────────────────────────────
  // Register & Login same user (end-to-end round trip)
  // ────────────────────────────────────────────────────────────────────────────
  test('Register and login same user (full round trip)', async ({ page }) => {
    const ts2 = Date.now();
    const roundUser = {
      username: `round_${ts2}`,
      name: `Round ${ts2}`,
      email: `round_${ts2}@timeleaf.test`,
      password: 'RoundPass99!',
    };

    // Register
    await page.goto('/register');
    await page.locator('input[name="username"]').fill(roundUser.username);
    await page.locator('input[name="display_name"]').fill(roundUser.name);
    await page.locator('input[name="email"]').fill(roundUser.email);
    await page.locator('input[name="password"]').fill(roundUser.password);
    await page.getByRole('button', { name: /Register/i }).click();
    await waitForPath(page, '/calendar');
    await page.screenshot({ path: 'test-results/screenshots/23-roundtrip-registered.png' });

    // Logout
    await openProfileDropdown(page);
    await page.getByRole('button', { name: /Sign out/i }).click();
    await waitForPath(page, '/login');

    // Login again
    await page.locator('input[name="username"]').fill(roundUser.username);
    await page.locator('input[name="password"]').fill(roundUser.password);
    await page.getByRole('button', { name: /Sign In/i }).click();
    await waitForPath(page, '/calendar');
    await page.screenshot({ path: 'test-results/screenshots/24-roundtrip-login.png' });
    await expect(page.locator('nav')).toContainText(roundUser.name.split(' ')[0]);
  });
});
