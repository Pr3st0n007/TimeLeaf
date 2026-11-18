import { expect, test, type Locator, type Page, type Route } from '@playwright/test';

const ownerId = '11111111-1111-4111-8111-111111111111';
const calendarId = '22222222-2222-4222-8222-222222222222';
const masterId = '33333333-3333-4333-8333-333333333333';
const overrideId = '44444444-4444-4444-8444-444444444444';

function monthOccurrence(dayOffset: number) {
  const now = new Date();
  const start = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), 12 + dayOffset, 10));
  return start.toISOString();
}

interface MockOptions {
  event: Record<string, unknown>;
  seriesEvent?: Record<string, unknown>;
  patch?: (route: Route, payload: Record<string, unknown>) => Promise<void>;
}

async function mockCalendar(page: Page, options: MockOptions) {
  const user = {
    id: ownerId,
    username: 'recurrence-fixture',
    display_name: 'Alex',
    timezone: 'UTC',
    language: 'en',
    default_event_calendar_id: calendarId,
  };
  await page.context().addCookies([{
    name: 'refresh_token',
    value: 'recurrence-fixture-only',
    url: test.info().project.use.baseURL!,
  }]);
  await page.route('**/api/**', async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname;
    let data: unknown = [];
    if (route.request().method() === 'PATCH' && path.startsWith('/api/v1/events/')) {
      const payload = route.request().postDataJSON() as Record<string, unknown>;
      if (options.patch) {
        await options.patch(route, payload);
        return;
      }
      data = options.event;
    } else if (path.includes('/auth/')) {
      data = { user, access_token: 'recurrence-fixture-only', expires_in: 900 };
    } else if (path.endsWith('/me')) {
      data = user;
    } else if (path === '/api/v1/calendars') {
      data = [{ id: calendarId, name: 'Family', color: '#2E6F40', role: 'owner' }];
    } else if (path === '/api/v1/events' || path === '/api/v1/events/people') {
      data = [options.event];
    } else if (path === `/api/v1/events/${options.event.id}`) {
      data = options.event;
    } else if (path === `/api/v1/events/${masterId}`) {
      data = options.seriesEvent ?? {
        ...options.event,
        id: masterId,
        parent_event_id: null,
        recurrence_rule: 'FREQ=DAILY',
        occurrence_start: null,
        version: options.event.series_version,
      };
    } else if (path === '/api/v1/people') {
      data = [];
    } else if (path.endsWith('/invitees')) {
      data = [];
    } else if (path.endsWith('/attendees')) {
      data = [];
    } else if (path.endsWith('/attachments') || path.endsWith('/comments') || path.endsWith('/reactions')) {
      data = path.endsWith('/comments') ? { items: [], next_cursor: null } : [];
    } else if (path.endsWith('/status')) {
      data = { needs_setup: false, allow_self_registration: false };
    } else if (path.endsWith('/notifications')) {
      data = { notifications: [], unread_count: 0 };
    }
    await route.fulfill({ json: { data, error: null } });
  });
}

function recurringEvent(overrides: Record<string, unknown> = {}) {
  const originalStart = monthOccurrence(0);
  return {
    id: overrideId,
    calendar_id: calendarId,
    recurrence_series_id: masterId,
    title: 'Original occurrence',
    description: null,
    start_at: monthOccurrence(1),
    end_at: new Date(Date.parse(monthOccurrence(1)) + 60 * 60_000).toISOString(),
    all_day: false,
    location: null,
    label_color: null,
    url: null,
    recurrence_rule: null,
    recurrence_until: null,
    occurrence_start: originalStart,
    parent_event_id: masterId,
    status: 'confirmed',
    pinned: false,
    reminder_offsets: [],
    version: 7,
    series_version: 11,
    can_edit: true,
    visibility: 'full',
    ...overrides,
  };
}

async function openEditor(page: Page, title: string) {
  await page.goto('/calendar');
  await page.getByText(title, { exact: true }).first().click();
  const detail = page.getByRole('dialog', { name: `Event details: ${title}` });
  await detail.getByRole('button', { name: 'Edit', exact: true }).click();
  return page.getByRole('dialog', { name: 'Edit Event', exact: true });
}

async function saveSingleOccurrence(page: Page, editor: Locator) {
  await editor.getByRole('button', { name: 'Save changes', exact: true }).click();
  const scope = page.getByRole('dialog', { name: 'Wie weit sollen die Änderungen gelten?' });
  await scope.getByRole('button', { name: 'Speichern', exact: true }).click();
}

test('editor sends only the changed field and the immutable moved-occurrence identity', async ({ page }) => {
  const event = recurringEvent();
  const patches: Array<{ url: string; payload: Record<string, unknown> }> = [];
  await mockCalendar(page, {
    event,
    patch: async (route, payload) => {
      patches.push({ url: route.request().url(), payload });
      await route.fulfill({ json: { data: event, error: null } });
    },
  });
  const editor = await openEditor(page, String(event.title));
  await editor.getByPlaceholder('Event title').fill('Renamed occurrence');

  await saveSingleOccurrence(page, editor);

  await expect.poll(() => patches.length).toBe(1);
  const request = patches[0]!;
  const url = new URL(request.url);
  expect(url.pathname).toBe(`/api/v1/events/${overrideId}`);
  expect(url.searchParams.get('scope')).toBe('this');
  expect(url.searchParams.get('occurrence_start')).toBe(event.occurrence_start);
  expect(request.payload).toEqual({
    title: 'Renamed occurrence',
    base_values: { title: event.title },
    version: event.version,
  });
});

test('editor keeps a real same-field conflict explicit before a confirmed overwrite', async ({ page }) => {
  const event = recurringEvent();
  const patches: Array<{ url: string; payload: Record<string, unknown> }> = [];
  await mockCalendar(page, {
    event,
    patch: async (route, payload) => {
      patches.push({ url: route.request().url(), payload });
      if (patches.length === 1) {
        await route.fulfill({
          status: 409,
          json: {
            data: null,
            error: {
              code: 'CONFLICT',
              message: 'Version conflict',
              details: {
                reason: 'field_conflict',
                conflicting_fields: ['title'],
                your_changes: { title: 'Local title' },
                current_server_state: { ...event, id: overrideId, version: 8, title: 'Server title' },
                base_values: { title: event.title },
              },
            },
          },
        });
        return;
      }
      await route.fulfill({ json: { data: { ...event, title: payload.title, version: 9 }, error: null } });
    },
  });
  const editor = await openEditor(page, String(event.title));
  await editor.getByPlaceholder('Event title').fill('Local title');
  await saveSingleOccurrence(page, editor);
  await expect(page.getByRole('heading', { name: '⚠️ Conflict Detected' })).toBeVisible();

  await page.getByRole('button', { name: 'Keep My Changes', exact: true }).click();

  await expect.poll(() => patches.length).toBe(2);
  expect(patches[1]!.payload).toEqual({
    title: 'Local title',
    base_values: { title: 'Server title' },
    version: 8,
  });
});

test('whole-series edits use the parent identity and series version', async ({ page }) => {
  const event = recurringEvent();
  const seriesEvent = {
    ...event,
    id: masterId,
    parent_event_id: null,
    recurrence_rule: 'FREQ=WEEKLY',
    title: 'Master title differs from override',
    occurrence_start: null,
    version: event.series_version,
  };
  const patches: Array<{ url: string; payload: Record<string, unknown> }> = [];
  await mockCalendar(page, {
    event,
    seriesEvent,
    patch: async (route, payload) => {
      patches.push({ url: route.request().url(), payload });
      await route.fulfill({ json: { data: event, error: null } });
    },
  });
  const editor = await openEditor(page, String(event.title));
  await editor.getByPlaceholder('Event title').fill('Series title');
  await editor.getByRole('button', { name: 'Save changes', exact: true }).click();
  const scope = page.getByRole('dialog', { name: 'Wie weit sollen die Änderungen gelten?' });
  await scope.getByRole('radio', { name: /Komplette Serie/ }).check();
  await scope.getByRole('button', { name: 'Speichern', exact: true }).click();

  await expect.poll(() => patches.length).toBe(1);
  const url = new URL(patches[0]!.url);
  expect(url.pathname).toBe(`/api/v1/events/${masterId}`);
  expect(url.searchParams.get('scope')).toBe('all');
  expect(url.searchParams.has('occurrence_start')).toBe(false);
  expect(patches[0]!.payload).toEqual({
    title: 'Series title',
    base_values: { title: seriesEvent.title },
    version: event.series_version,
  });
});

test('deleted occurrence closes the editor after an understandable warning', async ({ page }) => {
  const event = recurringEvent();
  let patchCount = 0;
  let warning = '';
  page.on('dialog', async (dialog) => {
    warning = dialog.message();
    await dialog.accept();
  });
  await mockCalendar(page, {
    event,
    patch: async (route) => {
      patchCount += 1;
      await route.fulfill({
        status: 409,
        json: {
          data: null,
          error: {
            code: 'CONFLICT',
            message: 'Occurrence was deleted',
            details: {
              reason: 'target_deleted',
              your_changes: { title: 'Too late' },
              current_server_state: { ...event },
              occurrence_start: event.occurrence_start,
            },
          },
        },
      });
    },
  });
  const editor = await openEditor(page, String(event.title));
  await editor.getByPlaceholder('Event title').fill('Too late');
  await saveSingleOccurrence(page, editor);

  await expect(editor).toBeHidden();
  expect(warning).toContain('deleted by another device');
  expect(patchCount).toBe(1);
});

test('calendar drag updates one recurring occurrence with its original identity', async ({ page }) => {
  const occurrenceStart = monthOccurrence(2);
  const movedStart = monthOccurrence(2);
  const event = recurringEvent({
    id: masterId,
    parent_event_id: null,
    recurrence_rule: 'FREQ=DAILY',
    occurrence_start: occurrenceStart,
    start_at: movedStart,
    end_at: new Date(Date.parse(movedStart) + 60 * 60_000).toISOString(),
    title: 'Drag recurrence',
    version: 5,
    series_version: 5,
  });
  const patches: Array<{ url: string; payload: Record<string, unknown> }> = [];
  await mockCalendar(page, {
    event,
    patch: async (route, payload) => {
      patches.push({ url: route.request().url(), payload });
      await route.fulfill({ json: { data: event, error: null } });
    },
  });
  await page.goto('/calendar');
  const source = page.locator('.fc-event-draggable').filter({ hasText: 'Drag recurrence' }).first();
  await expect(source).toBeVisible();
  const nextDate = new Date(new Date(movedStart).getTime() + 24 * 60 * 60_000).toISOString().slice(0, 10);
  const target = page.locator(`.fc-daygrid-day[data-date="${nextDate}"]`);
  await source.dragTo(target, { targetPosition: { x: 30, y: 30 } });

  await expect.poll(() => patches.length).toBe(1);
  const request = patches[0]!;
  const url = new URL(request.url);
  expect(url.searchParams.get('scope')).toBe('this');
  expect(url.searchParams.get('occurrence_start')).toBe(occurrenceStart);
  expect(request.payload).toMatchObject({
    base_values: {
      start_at: movedStart,
      end_at: event.end_at,
    },
    version: 5,
  });
  expect(request.payload.start_at).not.toBe(movedStart);
});
