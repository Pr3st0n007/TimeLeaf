import { test, expect } from '@playwright/test';

test('saves multi-state holiday settings and applies the canonical selection', async ({ page, context }, testInfo) => {
  await page.setViewportSize({ width: 1280, height: 1000 });
  await page.clock.setFixedTime(new Date('2026-11-01T10:00:00Z'));
  await context.addCookies([{
    name: 'refresh_token',
    value: 'holiday-settings-fixture',
    url: testInfo.project.use.baseURL!,
    httpOnly: true,
  }]);

  let user = {
    id: 'holiday-user',
    username: 'holiday-user',
    email: 'holiday@example.com',
    display_name: 'Holiday Settings',
    timezone: 'Europe/Berlin',
    use_browser_timezone: false,
    language: 'en',
    date_format: 'iso',
    time_format: 'h24',
    week_start: 1,
    german_states: ['BW', 'NW'],
    german_state: 'BW',
    public_holidays_enabled: true,
    default_event_calendar_id: 'holiday-calendar',
    default_task_calendar_id: 'holiday-calendar',
    default_memo_calendar_id: 'holiday-calendar',
    is_admin: false,
  };
  const savedProfiles: Record<string, unknown>[] = [];

  await page.route('**/api/**', async route => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    let data: unknown = [];
    if (path.includes('/auth/refresh')) {
      data = { user, access_token: 'holiday-settings-fixture', expires_in: 900 };
    } else if (path.endsWith('/users/me')) {
      if (request.method() === 'PATCH') {
        const patch = request.postDataJSON() as Record<string, unknown>;
        savedProfiles.push(patch);
        const germanStates = (patch.german_states as string[] | undefined) ?? [];
        user = {
          ...user,
          ...patch,
          german_states: germanStates,
          german_state: germanStates[0] ?? null,
        } as typeof user;
        data = user;
      } else {
        data = user;
      }
    } else if (path.endsWith('/setup/status')) {
      data = { needs_setup: false, allow_self_registration: false };
    } else if (path.endsWith('/calendars')) {
      data = [{ id: 'holiday-calendar', name: 'Main calendar', color: '#368F6A', owner_id: user.id }];
    }
    await route.fulfill({ json: { data, error: null } });
  });

  await page.goto('/settings');
  const states = page.getByRole('group', { name: 'German federal states', exact: true });
  await expect(states.getByRole('checkbox')).toHaveCount(16);
  await expect(states.getByRole('checkbox', { name: 'Baden-Württemberg', exact: true })).toBeChecked();
  await expect(states.getByRole('checkbox', { name: 'Nordrhein-Westfalen', exact: true })).toBeChecked();

  const visibility = page.getByRole('checkbox', { name: 'Show German public holidays', exact: true });
  await visibility.uncheck();
  await expect(states.getByRole('checkbox', { name: 'Baden-Württemberg', exact: true })).toBeDisabled();
  await expect(states.getByRole('checkbox', { name: 'Baden-Württemberg', exact: true })).toBeChecked();
  await visibility.check();
  await expect(states.getByRole('checkbox', { name: 'Baden-Württemberg', exact: true })).toBeEnabled();

  await page.getByRole('button', { name: 'Save profile', exact: true }).click();
  await expect(page.getByText('Profile updated', { exact: true })).toBeVisible();
  expect(savedProfiles.at(-1)).toMatchObject({
    public_holidays_enabled: true,
    german_states: ['BW', 'NW'],
  });

  await page.getByRole('link', { name: 'Calendar', exact: true }).click();
  await expect(page.getByLabel('Allerheiligen', { exact: true })).toHaveCount(1);
  await page.getByRole('button', { name: 'week', exact: true }).click();
  await expect(page.getByLabel('Allerheiligen', { exact: true })).toHaveCount(1);
  await page.getByRole('button', { name: 'day', exact: true }).click();
  await expect(page.getByLabel('Allerheiligen', { exact: true })).toHaveCount(1);

  await page.goto('/settings');
  await page.getByRole('checkbox', { name: 'Show German public holidays', exact: true }).uncheck();
  await page.getByRole('button', { name: 'Save profile', exact: true }).click();
  await expect(page.getByText('Profile updated', { exact: true })).toBeVisible();
  expect(savedProfiles.at(-1)).toMatchObject({
    public_holidays_enabled: false,
    german_states: ['BW', 'NW'],
  });
  await page.getByRole('link', { name: 'Calendar', exact: true }).click();
  await expect(page.getByLabel('Allerheiligen', { exact: true })).toHaveCount(0);

  await page.goto('/settings');
  await expect(states.getByRole('checkbox', { name: 'Baden-Württemberg', exact: true })).toBeDisabled();
  await expect(states.getByRole('checkbox', { name: 'Baden-Württemberg', exact: true })).toBeChecked();
  await page.getByRole('checkbox', { name: 'Show German public holidays', exact: true }).check();
  await states.getByRole('checkbox', { name: 'Baden-Württemberg', exact: true }).uncheck();
  await states.getByRole('checkbox', { name: 'Nordrhein-Westfalen', exact: true }).uncheck();
  await page.getByRole('button', { name: 'Save profile', exact: true }).click();
  await expect(page.getByText('Profile updated', { exact: true })).toBeVisible();
  expect(savedProfiles.at(-1)).toMatchObject({ german_states: [] });
  await page.getByRole('link', { name: 'Calendar', exact: true }).click();
  await page.getByRole('link', { name: 'Calendar', exact: true }).click();
  await expect(page.getByLabel('Allerheiligen', { exact: true })).toHaveCount(0);
});
