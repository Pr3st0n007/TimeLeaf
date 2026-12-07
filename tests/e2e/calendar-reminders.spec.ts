import { test, expect, type Page } from '@playwright/test';

async function signIn(page: Page, username: string, password: string) {
  await page.goto('/login');
  await page.locator('input[name="username"]').fill(username);
  await page.locator('input[name="password"]').fill(password);
  await page.getByRole('button', { name: 'Sign In', exact: true }).click();
  await expect(page).toHaveURL(/\/calendar$/, { timeout: 15_000 });
}

for (const viewport of [{ width: 1440, height: 1000 }, { width: 390, height: 844 }]) {
  test(`calendar reminders without participants, snooze and personal confirmation at ${viewport.width}px`, async ({ page, request }, testInfo) => {
    test.setTimeout(120_000);
    await page.setViewportSize(viewport);
    const username = `reminder_${Date.now()}_${viewport.width}`;
    const password = 'DevelopmentOnly123!';
    const account = { username, password, display_name: `Reminder ${viewport.width}` };
    const status = await (await request.get('/api/v1/setup/status')).json();
    const created = status.data.needs_setup
      ? await request.post('/api/v1/setup/bootstrap', { data: { ...account, allow_self_registration: true } })
      : await request.post('/api/v1/auth/register', { data: account });
    expect(created.status(), 'Use a disposable database with registration enabled').toBe(201);
    const login = await request.post('/api/v1/auth/login', { data: { username, password } });
    const headers = { Authorization: `Bearer ${(await login.json()).data.access_token}` };
    const calendar = (await (await request.get('/api/v1/calendars', { headers })).json()).data[0];

    await signIn(page, username, password);
    await page.goto('/settings');
    await page.getByRole('tab', { name: 'Calendars', exact: true }).click();
    await page.getByRole('button', { name: 'Open settings', exact: true }).first().click();
    const settings = page.getByRole('region', { name: 'Calendar reminders', exact: true });
    await settings.getByRole('checkbox', { name: 'Default reminder for events' }).check();
    await expect(settings.getByRole('checkbox', { name: '1 day before' })).toBeChecked();
    await settings.getByLabel('Time (all-day events)', { exact: true }).fill('00:00');
    await settings.getByRole('combobox', { name: 'Repeat until confirmed' }).selectOption('1440');
    const saved = page.waitForResponse((response) => response.url().endsWith('/reminders') && response.request().method() === 'PUT');
    await settings.getByRole('button', { name: 'Save reminders' }).click();
    expect((await saved).status()).toBe(200);
    const subscribed = page.waitForResponse((response) => response.url().endsWith('/subscription') && response.request().method() === 'PUT');
    await settings.getByRole('checkbox', { name: 'Enable reminders for me' }).click();
    expect((await subscribed).status()).toBe(200);
    await expect(settings.getByRole('checkbox', { name: 'Enable reminders for me' })).toBeChecked();
    await settings.screenshot({ path: testInfo.outputPath('reminder-settings.png') });

    const start = new Date();
    start.setUTCHours(0, 0, 0, 0);
    start.setUTCDate(start.getUTCDate() + 1);
    const title = `Birthday ${viewport.width}`;
    const eventResponse = await request.post('/api/v1/events', { headers, data: {
      calendar_id: calendar.id, title, start_at: start.toISOString(), end_at: new Date(start.getTime() + 86_400_000).toISOString(),
      all_day: true, recurrence_rule: 'FREQ=YEARLY', participant_ids: [],
    } });
    expect(eventResponse.status()).toBe(201);
    const event = (await eventResponse.json()).data;
    expect(event.event_reminder_default).toEqual({
      mode: 'inherit',
      reminder_offsets: [],
      time_of_day: '09:00',
      repeat_minutes: null,
    });
    const attendees = await request.get(`/api/v1/events/${event.id}/attendees`, { headers });
    expect(attendees.status()).toBe(200);
    expect((await attendees.json()).data).toEqual([]);
    await expect.poll(async () => {
      const response = await request.get('/api/v1/notifications', { headers });
      return (await response.json()).data.some((notification: { reference_id: string; calendar_reminder: boolean }) => notification.reference_id === event.id && notification.calendar_reminder);
    }, { timeout: 45_000, intervals: [1000, 2000] }).toBe(true);

    await page.getByRole('button', { name: 'Notifications', exact: true }).click();
    await expect(page.getByRole('button', { name: 'Confirm', exact: true })).toBeVisible();
    await expect(page.getByText(title, { exact: true })).toBeVisible();
    const snoozed = page.waitForResponse((response) => response.url().endsWith('/snooze'));
    await page.getByRole('combobox', { name: 'Remind me later', exact: true }).selectOption('60');
    expect((await snoozed).status()).toBe(200);
    const afterSnooze = (await (await request.get('/api/v1/notifications', { headers })).json()).data[0];
    expect(new Date(afterSnooze.next_reminder_at).getTime()).toBeGreaterThan(Date.now() + 55 * 60_000);
    expect(afterSnooze.confirmed_at).toBeNull();
    await page.screenshot({ path: testInfo.outputPath('reminder-snoozed.png') });

    const secondTab = await page.context().newPage();
    await secondTab.goto('/calendar');
    await secondTab.getByRole('button', { name: 'Notifications', exact: true }).click();
    await expect(secondTab.getByRole('button', { name: 'Confirm', exact: true })).toBeVisible();
    const confirmed = page.waitForResponse((response) => response.url().endsWith('/confirm'));
    await page.getByRole('button', { name: 'Confirm', exact: true }).click();
    expect((await confirmed).status()).toBe(200);
    await expect(page.getByText('Confirmed', { exact: true })).toBeVisible();
    await expect(secondTab.getByText('Confirmed', { exact: true })).toBeVisible({ timeout: 35_000 });
    await expect(secondTab.getByRole('button', { name: 'Confirm', exact: true })).toHaveCount(0);
    await secondTab.close();
    await page.screenshot({ path: testInfo.outputPath('reminder-confirmed.png') });
  });
}