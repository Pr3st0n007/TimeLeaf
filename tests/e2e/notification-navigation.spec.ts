import { test, expect, type Page } from '@playwright/test';

const userId = '10000000-0000-4000-8000-000000000001';
const calendarId = '20000000-0000-4000-8000-000000000001';
const eventId = '30000000-0000-4000-8000-000000000001';
const notificationId = '40000000-0000-4000-8000-000000000001';
const user = {
  id: userId,
  username: 'notification-test',
  display_name: 'Notification Test',
  timezone: 'UTC',
  use_browser_timezone: false,
  language: 'en',
  date_format: 'iso',
  time_format: 'h24',
  role: 'admin',
};

const event = {
  id: eventId,
  calendar_id: calendarId,
  created_by: userId,
  title: 'Calendar event title',
  description: null,
  start_at: '2026-10-19T10:00:00.000Z',
  end_at: '2026-10-19T11:00:00.000Z',
  all_day: false,
  status: 'confirmed',
  version: 1,
  can_edit: true,
  visibility: 'full',
  recurrence_rule: 'FREQ=DAILY',
};

type MockOptions = {
  notificationUserId?: string;
  targetUnavailable?: boolean;
  failedReadAttempts?: number;
};

async function mockApi(page: Page, options: MockOptions = {}) {
  await page.clock.setFixedTime(new Date('2026-10-19T10:00:00.000Z'));
  let readCalls = 0;
  let confirmCalls = 0;
  let snoozeCalls = 0;
  const notification = {
    id: notificationId,
    user_id: options.notificationUserId ?? userId,
    type: 'reminder',
    reference_type: 'event',
    reference_id: eventId,
    payload: { title: 'Reminder notification title', calendar_reminder: true },
    occurrence_start: null,
    created_at: '2026-10-19T08:00:00.000Z',
    read_at: null,
    calendar_reminder: true,
    confirmed_at: null,
    next_reminder_at: null,
  };
  await page.route('**/api/**', async (route) => {
    const request = route.request();
    const { pathname } = new URL(request.url());
    const method = request.method();
    let data: unknown = [];
    let status = 200;

    if (pathname === '/api/auth/login' && method === 'POST') {
      await route.fulfill({
        status,
        headers: { 'Set-Cookie': 'refresh_token=notification-test; Path=/; HttpOnly; SameSite=Lax' },
        json: { data: { user, access_token: 'notification-test', expires_in: 900 }, error: null },
      });
      return;
    }
    if (pathname === '/api/auth/refresh') {
      data = { user, access_token: 'notification-test', expires_in: 900 };
    } else if (pathname.endsWith('/setup/status')) {
      data = { needs_setup: false, allow_self_registration: false };
    } else if (pathname.endsWith('/users/me')) {
      data = user;
    } else if (pathname.endsWith('/notifications/unread-count')) {
      data = { count: 1 };
    } else if (pathname === '/api/v1/notifications' && method === 'GET') {
      data = [notification];
    } else if (pathname === `/api/v1/notifications/${notificationId}/read`) {
      readCalls += 1;
      if (readCalls <= (options.failedReadAttempts ?? 0)) status = 503;
      data = status === 200 ? { success: true } : null;
    } else if (pathname.endsWith('/confirm')) {
      confirmCalls += 1;
      data = { success: true };
    } else if (pathname.endsWith('/snooze')) {
      snoozeCalls += 1;
      data = { success: true };
    } else if (pathname.endsWith('/calendars')) {
      data = [{ id: calendarId, name: 'Notification Calendar', color: '#368F6A', owner_id: userId }];
    } else if (pathname.endsWith('/events/people')) {
      data = [];
    } else if (pathname === `/api/v1/events/${eventId}`) {
      if (options.targetUnavailable) {
        status = 404;
        data = null;
      } else {
        data = event;
      }
    } else if (pathname === '/api/v1/events') {
      data = [event];
    } else if (pathname.startsWith('/api/v1/events/')) {
      data = pathname.endsWith('/comments') ? { items: [], next_cursor: null } : [];
    } else if (pathname === '/api/v1/tasks') {
      data = [];
    }

    await route.fulfill({
      status,
      json: status === 200
        ? { data, error: null }
        : { data: null, error: { code: 'NOT_FOUND', message: 'Target unavailable' } },
    });
  });

  return {
    get readCalls() { return readCalls; },
    get confirmCalls() { return confirmCalls; },
    get snoozeCalls() { return snoozeCalls; },
  };
}

async function openNotifications(page: Page) {
  await page.getByRole('button', { name: 'Notifications', exact: true }).click();
  const target = page.getByRole('button').filter({ hasText: 'Reminder notification title' });
  await expect(target).toBeVisible();
  return target;
}

test.describe('notification navigation', () => {
  test('keeps failed targets unread and does not acknowledge reminder actions as reading', async ({ page, context }) => {
    const api = await mockApi(page, { targetUnavailable: true });
    await context.addCookies([{ name: 'refresh_token', value: 'notification-test', url: 'http://localhost:3001', httpOnly: true }]);
    await page.goto('/calendar');

    const target = await openNotifications(page);
    await page.getByRole('button', { name: 'Confirm', exact: true }).click();
    await expect.poll(() => api.confirmCalls).toBe(1);
    await page.getByRole('combobox', { name: 'Remind me later', exact: true }).selectOption('60');
    await expect.poll(() => api.snoozeCalls).toBe(1);
    await expect.poll(() => api.readCalls).toBe(0);

    await target.click();
    await expect(page.getByText('This notification’s target is no longer available. It remains unread.', { exact: true })).toBeVisible();
    await expect.poll(() => api.readCalls).toBe(0);
  });

  test('does not resume a pending notification for a different account', async ({ page }) => {
    const api = await mockApi(page);
    const otherOwner = '10000000-0000-4000-8000-000000000002';
    await page.goto('/login');
    await page.evaluate(({ owner, notification }) => {
      sessionStorage.setItem('timeleaf.pending-notification-navigation', JSON.stringify({
        ownerUserId: owner,
        notificationId: notification,
        url: `/calendar?notificationId=${notification}&notificationUser=${owner}&notificationEvent=${'30000000-0000-4000-8000-000000000001'}`,
      }));
    }, { owner: otherOwner, notification: notificationId });

    await page.getByRole('textbox').nth(0).fill(user.username);
    await page.getByRole('textbox').nth(1).fill('unused-by-mock');
    await page.getByRole('button', { name: 'Sign In', exact: true }).click();

    await expect(page.getByText('This notification belongs to a different account. It was not opened.', { exact: true })).toBeVisible();
    await expect.poll(() => api.readCalls).toBe(0);
  });

  test('shows read-sync failures and lets the owner retry them', async ({ page, context }) => {
    const api = await mockApi(page, { failedReadAttempts: 3 });
    await context.addCookies([{ name: 'refresh_token', value: 'notification-test', url: 'http://localhost:3001', httpOnly: true }]);
    await page.goto('/calendar');
    await (await openNotifications(page)).click();

    await expect(page.getByRole('dialog', { name: 'Event details: Calendar event title', exact: true })).toBeVisible();
    await expect.poll(() => api.readCalls, { timeout: 15_000 }).toBe(3);
    await page.getByRole('button', { name: 'Close event details', exact: true }).click();
    await page.getByRole('button', { name: 'Notifications', exact: true }).click({ force: true });
    await expect(page.getByText('The target opened, but its read status could not be synchronized.', { exact: true })).toBeVisible();
    await page.getByRole('button', { name: 'Retry', exact: true }).click();
    await expect.poll(() => api.readCalls).toBe(4);
  });

});
