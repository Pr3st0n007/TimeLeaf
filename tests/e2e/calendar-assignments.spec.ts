import { test, expect, type Page } from '@playwright/test';

const ownerId = '11111111-1111-4111-8111-111111111111';
const calendarId = '22222222-2222-4222-8222-222222222222';
const groupId = '33333333-3333-4333-8333-333333333333';
const managedId = '44444444-4444-4444-8444-444444444444';
const personalCalendarId = '66666666-6666-4666-8666-666666666666';
const people = [
  { id: ownerId, user_id: ownerId, display_name: 'Alex' },
  { id: managedId, user_id: null, display_name: 'Sam' },
];

async function mockCalendar(
  page: Page,
  mode: 'creator' | 'all' | 'none',
  includeTaskFixtures = false,
  includeNoAttendeeEvent = false,
) {
  const user = {
    id: ownerId, username: 'assignment-fixture', display_name: 'Alex', timezone: 'UTC', language: 'en',
    default_event_calendar_id: calendarId, default_task_calendar_id: calendarId,
  };
  await page.context().addCookies([{ name: 'refresh_token', value: 'assignment-fixture-only', url: test.info().project.use.baseURL! }]);
  const saved: Record<string, unknown>[] = [];
  await page.route('**/api/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    let data: unknown = [];
    if (route.request().method() === 'POST' && (path === '/api/v1/events' || path === '/api/v1/tasks')) {
      const payload = route.request().postDataJSON();
      saved.push(payload);
      data = { ...payload, id: '55555555-5555-4555-8555-555555555555', version: 1 };
    } else if (path.includes('/auth/')) data = { user, access_token: 'assignment-fixture-only', expires_in: 900 };
    else if (path.endsWith('/me')) data = user;
    else if (path === '/api/v1/tasks' && includeTaskFixtures) {
      const today = new Date().toISOString().slice(0, 10);
      data = [
        { id: '77777777-7777-4777-8777-777777777777', calendar_id: calendarId, assigned_to: ownerId, assignee_ids: [ownerId], title: 'Alex task', due_date: today, status: 'open' },
        { id: '88888888-8888-4888-8888-888888888888', calendar_id: calendarId, assigned_to: managedId, assignee_ids: [managedId], title: 'Sam task', due_date: today, status: 'open' },
        { id: '99999999-9999-4999-8999-999999999999', calendar_id: calendarId, assigned_to: null, assignee_ids: [], title: 'Unassigned task', due_date: today, status: 'open' },
      ];
    } else if (path === '/api/v1/events' && includeNoAttendeeEvent) {
      const start = new Date();
      data = [{
        id: 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',
        calendar_id: calendarId,
        title: 'No-attendee event',
        start_at: start.toISOString(),
        end_at: new Date(start.getTime() + 60 * 60 * 1000).toISOString(),
        all_day: false,
        status: 'confirmed',
        version: 1,
        visibility: 'full',
        can_edit: true,
      }];
    } else if (path.endsWith('/calendars')) data = [{
      id: calendarId, group_id: groupId, name: 'Family', color: '#2E6F40', role: 'owner',
      default_event_assignment: mode, default_task_assignment: mode,
    }, {
      id: personalCalendarId, group_id: null, name: 'Personal', color: '#2E6F40', role: 'owner',
      default_event_assignment: 'creator', default_task_assignment: 'creator',
    }];
    else if (path.endsWith('/invitees')) data = new URL(route.request().url()).searchParams.get('calendar_id') === personalCalendarId ? [people[0]] : people;
    else if (path === '/api/v1/people') data = people;
    else if (path.endsWith('/status')) data = { needs_setup: false, allow_self_registration: false };
    else if (path.endsWith('/notifications')) data = { notifications: [], unread_count: 0 };
    await route.fulfill({ json: { data, error: null } });
  });
  return saved;
}

for (const width of [1440, 390]) {
  for (const mode of ['creator', 'all', 'none'] as const) {
    test(`task ${mode} default and individual add-all at ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height: 1000 });
      const saved = await mockCalendar(page, mode);
      await page.goto('/tasks');
      await page.getByRole('button', { name: '+ New task', exact: true }).click();
      const dialog = page.getByRole('dialog', { name: 'New task', exact: true });
      await expect(dialog.getByRole('button', { name: 'Add all current group members' })).toBeEnabled();
      if (mode === 'none') await expect(dialog.getByRole('checkbox', { name: 'Alex', exact: true })).not.toBeChecked();
      else await expect(dialog.getByRole('checkbox', { name: 'Alex', exact: true })).toBeChecked();
      if (mode === 'all') await expect(dialog.getByRole('checkbox', { name: 'Sam', exact: true })).toBeChecked();
      else await expect(dialog.getByRole('checkbox', { name: 'Sam', exact: true })).not.toBeChecked();
      await expect(dialog.getByRole('radio')).toHaveCount(0);
      await dialog.screenshot({ path: test.info().outputPath('task-assignments.png') });
      await dialog.getByRole('button', { name: 'Add all current group members' }).click();
      await expect(dialog.getByRole('checkbox', { name: 'Sam', exact: true })).toBeChecked();
      await dialog.getByRole('checkbox', { name: 'Sam', exact: true }).uncheck();
      await dialog.getByRole('textbox', { name: 'Task title' }).fill('Assignment snapshot');
      await dialog.getByRole('button', { name: 'Create', exact: true }).click();
      await expect.poll(() => saved.length).toBe(1);
      expect(saved[0]).toMatchObject({ assignee_ids: [ownerId], assignee_group_id: null });
      await expect(dialog).toBeHidden();
    });

    test(`event ${mode} default and individual add-all at ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height: 1000 });
      const saved = await mockCalendar(page, mode);
      await page.goto('/calendar');
      await page.getByRole('button', { name: '+ New Event', exact: true }).click();
      const dialog = page.getByRole('dialog');
      const participants = dialog.getByRole('group', { name: 'Attendees', exact: true });
      await expect(participants.getByRole('button', { name: 'Add all current group members' })).toBeEnabled();
      if (mode === 'none') await expect(participants.getByRole('checkbox', { name: 'Alex', exact: true })).not.toBeChecked();
      else await expect(participants.getByRole('checkbox', { name: 'Alex', exact: true })).toBeChecked();
      if (mode === 'all') await expect(participants.getByRole('checkbox', { name: 'Sam', exact: true })).toBeChecked();
      else await expect(participants.getByRole('checkbox', { name: 'Sam', exact: true })).not.toBeChecked();
      await expect(participants.getByRole('radio')).toHaveCount(0);
      await dialog.screenshot({ path: test.info().outputPath('event-participants.png') });
      await participants.getByRole('searchbox', { name: 'Find people' }).fill('Alex');
      await participants.getByRole('button', { name: 'Add all current group members' }).click();
      await expect(participants.getByRole('list', { name: 'Selected participants' }).getByRole('listitem')).toHaveCount(2);
      await participants.getByRole('searchbox', { name: 'Find people' }).clear();
      await expect(participants.getByRole('checkbox', { name: 'Sam optional', exact: true })).not.toBeChecked();
      await participants.getByRole('checkbox', { name: 'Sam optional', exact: true }).check();
      await dialog.getByRole('textbox', { name: 'Event title' }).fill('Assignment snapshot');
      await dialog.getByRole('button', { name: 'Create', exact: true }).click();
      await expect.poll(() => saved.length).toBe(1);
      expect(saved[0]).toMatchObject({ participant_ids: [ownerId, managedId], optional_participant_ids: [managedId], attendee_group_id: null });
      await expect(dialog).toBeHidden();
    });
  }
  test(`event can be created without participants at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 1000 });
    const saved = await mockCalendar(page, 'creator');
    await page.goto('/calendar');
    await page.getByRole('button', { name: '+ New Event', exact: true }).click();
    const dialog = page.getByRole('dialog');
    const participants = dialog.getByRole('group', { name: 'Attendees', exact: true });
    await expect(participants.getByRole('checkbox', { name: 'Alex', exact: true })).toBeChecked();
    await participants.getByRole('button', { name: 'No attendees', exact: true }).click();
    await expect(participants.getByRole('status')).toHaveText('No attendees selected. This event will only appear on its calendar.');
    await expect(participants.getByRole('checkbox', { name: 'Alex', exact: true })).not.toBeChecked();
    await dialog.getByRole('textbox', { name: 'Event title' }).fill('Focus time');
    await dialog.getByRole('button', { name: 'Create', exact: true }).click();
    await expect.poll(() => saved.length).toBe(1);
    expect(saved[0]).toMatchObject({ participant_ids: [], attendee_group_id: null });
  });
  test(`event color picker applies RGBA drafts and discards cancelled edits at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 1000 });
    const saved = await mockCalendar(page, 'creator');
    await page.goto('/calendar');
    await page.getByRole('button', { name: '+ New Event', exact: true }).click();
    const eventDialog = page.getByRole('dialog').first();
    await eventDialog.getByRole('checkbox', { name: 'Custom event color' }).check();

    const openPicker = eventDialog.getByRole('button', { name: /Choose color/ });
    await openPicker.click();
    let picker = page.getByRole('dialog', { name: 'Choose color' });
    await expect(picker.getByRole('slider')).toHaveCount(3);
    const hex = picker.getByRole('textbox', { name: 'Hex color' });
    await hex.fill('#FF000080');
    await expect(picker.getByRole('button', { name: 'Use color' })).toBeEnabled();
    await picker.getByRole('button', { name: /Presets: #1D4ED8/ }).click();
    await expect(hex).toHaveValue('#1D4ED880');
    await picker.screenshot({ path: test.info().outputPath('color-picker.png') });
    await page.keyboard.press('Escape');
    await expect(picker).toBeHidden();

    await openPicker.click();
    picker = page.getByRole('dialog', { name: 'Choose color' });
    await expect(picker.getByRole('textbox', { name: 'Hex color' })).toHaveValue('#2E6F40FF');
    await picker.getByRole('textbox', { name: 'Hex color' }).fill('#00FF0000');
    await page.mouse.click(8, 8);
    await expect(picker).toBeHidden();

    await openPicker.click();
    picker = page.getByRole('dialog', { name: 'Choose color' });
    await expect(picker.getByRole('textbox', { name: 'Hex color' })).toHaveValue('#2E6F40FF');
    await picker.getByRole('textbox', { name: 'Hex color' }).fill('#1234567');
    await expect(picker.getByRole('alert')).toHaveText('Enter #RRGGBB or #RRGGBBAA');
    await expect(picker.getByRole('button', { name: 'Use color' })).toBeDisabled();
    await picker.getByRole('textbox', { name: 'Hex color' }).fill('#FF000080');
    await picker.getByRole('button', { name: 'Use color' }).click();
    await expect(eventDialog.getByRole('button', { name: /Choose color/ })).toContainText('#FF000080');

    await eventDialog.getByRole('textbox', { name: 'Event title' }).fill('Half-transparent event');
    await eventDialog.getByRole('button', { name: 'Create', exact: true }).click();
    await expect.poll(() => saved.length).toBe(1);
    expect(saved[0]).toMatchObject({ label_color: '#FF000080' });
  });
  test(`calendar shows attendee-free events unless filtered by people at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 1000 });
    await mockCalendar(page, 'creator', false, true);
    await page.goto('/calendar');
    await expect(page.getByText('No-attendee event').first()).toBeVisible();

    await page.getByRole('checkbox', { name: 'Alex', exact: true }).check();

    await expect(page.getByText('No-attendee event')).toHaveCount(0);
  });
  test(`calendar people filter limits task chips to selected assignees at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 1000 });
    await mockCalendar(page, 'creator', true);
    await page.goto('/calendar');
    await expect(page.getByText('Alex task')).toBeVisible();
    await expect(page.getByText('Sam task')).toBeVisible();
    await expect(page.getByText('Unassigned task')).toBeVisible();

    await page.getByRole('checkbox', { name: 'Alex', exact: true }).check();

    await expect(page.getByText('Alex task')).toBeVisible();
    await expect(page.getByText('Sam task')).toBeHidden();
    await expect(page.getByText('Unassigned task')).toBeHidden();
  });
  for (const kind of ['task', 'event'] as const) {
    test(`${kind} selection is unavailable when the roster fails at ${width}px`, async ({ page }) => {
      await page.setViewportSize({ width, height: 1000 });
      await mockCalendar(page, 'all');
      await page.route('**/api/v1/events/invitees?**', (route) => route.fulfill({
        status: 503, json: { data: null, error: { code: 'UNAVAILABLE', message: 'Calendar members unavailable' } },
      }));
      await page.goto(kind === 'task' ? '/tasks' : '/calendar');
      await page.getByRole('button', { name: kind === 'task' ? '+ New task' : '+ New Event', exact: true }).click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByRole('button', { name: 'Add all current group members' })).toBeDisabled();
      await expect(dialog.getByRole('alert')).toHaveText('Calendar members unavailable', { timeout: 15_000 });
      await dialog.getByRole('textbox', { name: kind === 'task' ? 'Task title' : 'Event title' }).fill('Unavailable roster');
      await expect(dialog.getByRole('button', { name: 'Create', exact: true })).toBeDisabled();
    });
  }
  test(`task calendar changes keep eligible people and explain removals at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 1000 });
    const saved = await mockCalendar(page, 'none');
    await page.goto('/tasks');
    await page.getByRole('button', { name: '+ New task', exact: true }).click();
    const dialog = page.getByRole('dialog', { name: 'New task', exact: true });
    await dialog.getByRole('button', { name: 'Add all current group members' }).click();
    await expect(dialog.getByRole('checkbox', { name: 'Sam', exact: true })).toBeChecked();
    await dialog.getByRole('combobox').first().selectOption(personalCalendarId);
    await expect(dialog.getByRole('checkbox', { name: 'Sam', exact: true })).toHaveCount(0);
    await expect(dialog.getByRole('checkbox', { name: 'Alex', exact: true })).toBeChecked();
    await expect(dialog.getByRole('status')).toHaveText('People outside the selected calendar were removed.');
    await expect(dialog.getByRole('button', { name: 'Add all calendar members', exact: true })).toBeEnabled();
    await dialog.getByRole('textbox', { name: 'Task title' }).fill('Moved selection');
    await dialog.getByRole('button', { name: 'Create', exact: true }).click();
    await expect.poll(() => saved.length).toBe(1);
    expect(saved[0]).toMatchObject({ calendar_id: personalCalendarId, assignee_ids: [ownerId] });
  });
}