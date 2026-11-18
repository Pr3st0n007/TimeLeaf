import { test, expect } from '@playwright/test';

for (const width of [1440, 390]) {
  test(`UTC appointments and floating all-day dates round-trip at ${width}px`, async ({ page, context }, testInfo) => {
    await page.setViewportSize({ width, height: 1000 });
    await page.clock.setFixedTime(new Date('2026-10-18T10:00:00Z'));
    await context.addCookies([{ name: 'refresh_token', value: 'timezone-fixture', url: testInfo.project.use.baseURL!, httpOnly: true }]);
    const user = { id: 'tz-user', username: 'tz-user', display_name: 'Timezone Test', timezone: 'Europe/Berlin',
      use_browser_timezone: false, language: 'en', date_format: 'iso', time_format: 'h24', role: 'admin' };
    const base = { calendar_id: 'tz-cal', created_by: user.id, status: 'confirmed', version: 1,
      can_edit: true, visibility: 'full', recurrence_rule: null };
    const events = [
      { ...base, id: 'all-day', title: 'Fixed date', start_at: '2026-10-18T00:00:00Z', end_at: '2026-10-19T00:00:00Z', all_day: true },
      { ...base, id: 'timed', title: 'UTC appointment', start_at: '2026-10-18T10:00:00Z', end_at: '2026-10-18T11:00:00Z', all_day: false },
    ];
    const saved: Record<string, unknown>[] = [];
    await page.route('**/api/**', async route => {
      const request = route.request();
      const path = new URL(request.url()).pathname;
      let data: unknown = [];
      if (path.includes('/auth/refresh')) data = { user, access_token: 'timezone-fixture', expires_in: 900 };
      else if (path.endsWith('/users/me')) data = user;
      else if (path.endsWith('/setup/status')) data = { needs_setup: false, allow_self_registration: false };
      else if (path.endsWith('/calendars')) data = [{ id: 'tz-cal', name: 'Timezone Calendar', color: '#368F6A', owner_id: user.id }];
      else if (path.endsWith('/comments')) data = { items: [], next_cursor: null };
      else if (path === '/api/v1/events' || path === '/api/v1/events/people') data = events;
      else if (events.some(event => path === `/api/v1/events/${event.id}`)) {
        const event = events.find(event => path === `/api/v1/events/${event.id}`)!;
        if (request.method() === 'PATCH') {
          const payload = request.postDataJSON();
          saved.push(payload);
          Object.assign(event, payload);
        }
        data = event;
      }
      await route.fulfill({ json: { data, error: null } });
    });
    await page.goto('/calendar');
    for (const timezone of ['Europe/Berlin', 'America/Los_Angeles', 'Pacific/Auckland', 'UTC']) {
      await page.getByRole('combobox', { name: 'Display timezone', exact: true }).selectOption(timezone);
      await expect(page.getByLabel(/^Fixed date:/)).toHaveCount(1);
      await expect(page.getByRole('gridcell', { name: /October 18, 2026/ })).toContainText('Fixed date');
      await expect(page.getByRole('gridcell', { name: /October 17, 2026/ })).not.toContainText('Fixed date');
      await expect(page.getByRole('gridcell', { name: /October 19, 2026/ })).not.toContainText('Fixed date');
    }
    await page.getByRole('combobox', { name: 'Display timezone', exact: true }).selectOption('America/Los_Angeles');
    for (const [title, dateText, start, end] of [
      ['Fixed date', '2026-10-18 – 2026-10-18 (all day)', '2026-10-18T00:00:00.000Z', '2026-10-19T00:00:00.000Z'],
      ['UTC appointment', '2026-10-18 03:00', '2026-10-18T10:00:00.000Z', '2026-10-18T11:00:00.000Z'],
    ]) {
      await page.getByLabel(new RegExp(`^${title}:`)).click();
      const details = page.getByRole('dialog', { name: `Event details: ${title}`, exact: true });
      await expect(details).toContainText(dateText);
      await details.getByRole('button', { name: 'Edit', exact: true }).click();
      const editor = page.getByRole('dialog', { name: 'Edit Event', exact: true });
      if (title === 'Fixed date') {
        await expect(editor.getByRole('button', { name: 'Start date', exact: true })).toHaveText('2026-10-18');
        await expect(editor.getByRole('button', { name: 'End date', exact: true })).toHaveText('2026-10-18');
      }
      await editor.getByRole('button', { name: 'Save changes', exact: true }).click();
      await expect(editor).toBeHidden();
      expect(saved.at(-1)).toMatchObject({ start_at: start, end_at: end, all_day: title === 'Fixed date' });
      expect(saved.at(-1)).not.toHaveProperty('timezone');
    }
    await page.screenshot({ path: testInfo.outputPath('timezone-dates.png'), fullPage: true });
  });

  test(`multi-day bars span dates and preserve event times at ${width}px`, async ({ page, context }, testInfo) => {
    await page.setViewportSize({ width, height: 1000 });
    await page.clock.setFixedTime(new Date('2026-10-18T10:00:00Z'));
    await context.addCookies([{ name: 'refresh_token', value: 'calendar-layout-fixture', url: testInfo.project.use.baseURL!, httpOnly: true }]);
    const user = { id: 'span-user', username: 'span-user', display_name: 'Calendar Preview', timezone: 'UTC',
      use_browser_timezone: false, language: 'en', date_format: 'iso', time_format: 'h24', role: 'admin' };
    const base = { calendar_id: 'span-cal', created_by: user.id, description: null, all_day: false,
      status: 'confirmed', version: 1, can_edit: true, visibility: 'full', recurrence_rule: null, label_color: null };
    const events = [
      { ...base, id: 'trip', title: 'Family trip', label_color: '#FF000080', start_at: '2026-10-15T18:00:00Z', end_at: '2026-10-21T10:00:00Z' },
      { ...base, id: 'overlap', title: 'Overlapping holiday '.repeat(12), label_color: '#00FF0000', start_at: '2026-10-16T12:00:00Z', end_at: '2026-10-20T10:00:00Z', pinned: true },
      { ...base, id: 'midnight', title: 'Midnight ending', start_at: '2026-10-18T18:00:00Z', end_at: '2026-10-19T00:00:00Z' },
      { ...base, id: 'boundary', title: 'Timezone boundary', start_at: '2026-10-18T23:00:00Z', end_at: '2026-10-19T01:00:00Z' },
      { ...base, id: 'limited', title: 'Limited visibility', visibility: 'title', label_color: '#FF000080', start_at: '2026-10-18T14:00:00Z', end_at: '2026-10-18T15:00:00Z' },
    ];
    const errors: string[] = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.route('**/api/**', async route => {
      const request = route.request();
      const path = new URL(request.url()).pathname;
      let data: unknown = [];
      if (path.includes('/auth/refresh')) data = { user, access_token: 'calendar-layout-fixture', expires_in: 900 };
      else if (path.endsWith('/users/me')) data = user;
      else if (path.endsWith('/setup/status')) data = { needs_setup: false, allow_self_registration: false };
      else if (path.endsWith('/calendars')) data = [{ id: 'span-cal', name: 'Family', color: '#368F6A', owner_id: user.id }];
      else if (path.endsWith('/comments')) data = { items: [], next_cursor: null };
      else if (path === '/api/v1/events/search') data = [events[0]];
      else if (path === '/api/v1/events' || path === '/api/v1/events/people') data = events;
      else if (events.some(event => path === `/api/v1/events/${event.id}`)) data = events.find(event => path.endsWith(`/${event.id}`));
      await route.fulfill({ json: { data, error: null } });
    });

    await page.goto('/calendar');
    const trip = page.getByLabel(/^Family trip:/);
    await expect(trip).toHaveCount(2);
    await expect(trip.first()).toHaveAttribute('aria-label', /^Family trip: Family,/);
    await expect(trip.first()).toHaveCSS('background-color', 'rgba(255, 0, 0, 0.5)');
    await expect(trip.first()).toHaveCSS('border-left-color', 'rgb(54, 143, 106)');
    await expect(trip.first()).toHaveCSS('border-left-width', '1px');
    await expect(trip.first()).toHaveCSS('border-right-width', '1px');
    await expect(trip.first()).toHaveCSS('border-top-left-radius', '7.2px');
    await expect(trip.first()).toHaveCSS('border-bottom-left-radius', '7.2px');
    await expect(trip.first()).toHaveCSS('border-top-right-radius', '7.2px');
    await expect(trip.first()).toHaveCSS('border-bottom-right-radius', '7.2px');
    expect(await trip.first().evaluate((node) => getComputedStyle(node, '::after').content)).toBe('"›"');
    const transparent = page.locator('.fc-event').filter({ hasText: 'Overlapping holiday' }).first();
    await expect(transparent).toHaveCSS('background-color', 'rgba(0, 255, 0, 0)');
    await expect(transparent.locator('.fc-event-main')).toHaveCSS('color', 'rgb(17, 24, 39)');
    const noLabel = page.getByLabel(/^Timezone boundary:/).first();
    await expect(noLabel).not.toHaveClass(/has-event-label-color/);
    await expect(noLabel).toHaveCSS('background-color', 'rgb(54, 143, 106)');
    await expect(noLabel).toHaveCSS('border-color', 'rgb(54, 143, 106)');
    const limited = page.getByLabel(/^Limited visibility:/);
    await expect(limited).not.toHaveClass(/has-event-label-color/);
    await expect(limited).toHaveCSS('background-color', 'rgb(54, 143, 106)');
    const dayButton = await page.getByRole('button', { name: 'day', exact: true }).boundingBox();
    expect(dayButton!.x + dayButton!.width).toBeLessThanOrEqual(width);
    const dateWidth = await page.getByRole('gridcell', { name: 'October 14, 2026', exact: true }).evaluate(node => node.getBoundingClientRect().width);
    expect((await trip.first().boundingBox())!.width).toBeGreaterThan(dateWidth * 3);
    const emptyDay = page.getByRole('gridcell', { name: 'October 14, 2026', exact: true });
    const occupiedDay = page.getByRole('gridcell', { name: /October 15, 2026/ });
    const dateOffsets = await Promise.all([emptyDay, occupiedDay].map(cell => cell.evaluate(node => {
      const number = node.querySelector('.fc-daygrid-day-number')!;
      return number.getBoundingClientRect().left - node.getBoundingClientRect().left;
    })));
    expect(dateOffsets[0]).toBeLessThanOrEqual(6);
    expect(Math.abs(dateOffsets[0] - dateOffsets[1])).toBeLessThan(1);
    const assertCenteredTripTitle = async () => {
      const offset = await trip.first().getByText('Family trip', { exact: true }).evaluate(node => {
        const clip = node.closest('.fc-event')!.getBoundingClientRect();
        const range = document.createRange();
        range.selectNodeContents(node);
        const text = range.getBoundingClientRect();
        return Math.abs(text.left + text.width / 2 - clip.left - clip.width / 2);
      });
      expect(offset).toBeLessThan(2);
    };
    await assertCenteredTripTitle();
    const assertClippedLongTitle = async () => {
      const title = page.locator('.fc-event-title').filter({ hasText: 'Overlapping holiday' }).first();
      await expect(title).toHaveCSS('text-overflow', 'clip');
      await expect(title).toHaveCSS('white-space', 'nowrap');
      await expect(title).toHaveCSS('overflow', 'hidden');
      expect(await title.evaluate(node => node.scrollWidth > node.clientWidth)).toBe(true);
    };
    await assertClippedLongTitle();
    await expect(page.getByLabel(/^Midnight ending:/)).toHaveCount(1);
    await expect(page.getByRole('gridcell', { name: /October 19, 2026/ })).not.toContainText('Midnight ending');
    await trip.first().click();
    const details = page.getByRole('dialog', { name: 'Event details: Family trip', exact: true });
    await expect(details).toContainText('2026-10-15 18:00');
    await expect(details).toContainText('2026-10-21 10:00');
    await expect(details).not.toContainText('(all day)');
    await expect(details.locator('.event-label-color-marker')).toHaveCSS('background-color', 'rgba(255, 0, 0, 0.5)');
    await expect(details.locator('.calendar-color-marker')).toHaveCSS('background-color', 'rgb(54, 143, 106)');
    await page.getByRole('button', { name: 'Close event details', exact: true }).click();
    await page.screenshot({ path: testInfo.outputPath('month-spanning.png'), fullPage: true });

    await noLabel.click();
    const noLabelDetails = page.getByRole('dialog', { name: 'Event details: Timezone boundary', exact: true });
    await expect(noLabelDetails.locator('.event-label-color-marker')).toHaveCount(0);
    await expect(noLabelDetails.locator('.calendar-color-marker')).toHaveCSS('background-color', 'rgb(54, 143, 106)');
    await page.getByRole('button', { name: 'Close event details', exact: true }).click();

    await page.getByRole('combobox', { name: 'Display timezone', exact: true }).selectOption('America/New_York');
    await expect(page.locator('.calendar-span').filter({ hasText: 'Timezone boundary' })).toHaveCount(0);
    await expect(page.getByLabel(/^Timezone boundary:/)).toHaveCount(1);
    await page.getByRole('combobox', { name: 'Display timezone', exact: true }).selectOption('UTC');

    await page.getByRole('button', { name: 'week', exact: true }).click();
    await expect(trip).toHaveCount(1);
    await expect(page.locator('.fc-timegrid-body').getByText('Family trip', { exact: true })).toHaveCount(0);
    await expect(page.locator('.fc-daygrid-body').getByText('Family trip', { exact: true })).toHaveCount(1);
    await expect(trip).not.toHaveClass(/fc-event-draggable/);
    await expect(trip).toHaveCSS('border-left-width', '1px');
    await expect(trip).toHaveCSS('border-right-width', '1px');
    await expect(trip).toHaveCSS('border-top-left-radius', '7.2px');
    await expect(trip).toHaveCSS('border-top-right-radius', '7.2px');
    await assertCenteredTripTitle();
    await assertClippedLongTitle();
    await page.screenshot({ path: testInfo.outputPath('week-spanning.png'), fullPage: true });

    await page.getByRole('button', { name: '3 Days', exact: true }).click();
    await expect(trip).toHaveCount(1);
    await expect(page.locator('.fc-timegrid-body').getByText('Family trip', { exact: true })).toHaveCount(0);
    await page.getByRole('button', { name: 'day', exact: true }).click();
    await expect(page.locator('.fc-timegrid-body').getByText('Family trip', { exact: true })).toHaveCount(1);
    await expect(page.locator('.fc-daygrid-body').getByText('Family trip', { exact: true })).toHaveCount(0);
    await expect(page.getByLabel(/^Family trip:/)).toHaveCSS('background-color', 'rgba(255, 0, 0, 0.5)');
    await expect(page.getByLabel(/^Family trip:/)).toHaveCSS('border-color', 'rgb(54, 143, 106)');

    await page.getByRole('button', { name: 'Search events', exact: true }).click();
    await page.getByRole('searchbox', { name: 'Search events', exact: true }).fill('Family trip');
    const searchResult = page.getByRole('option', { name: /Family trip, Family,/ });
    await expect(searchResult).toBeVisible();
    await expect(searchResult.locator('.calendar-color-marker')).toHaveCSS('background-color', 'rgb(54, 143, 106)');
    await expect(searchResult.locator('.event-label-color-marker')).toHaveCSS('background-color', 'rgba(255, 0, 0, 0.5)');
    await searchResult.click();
    await expect(page.getByRole('dialog', { name: 'Event details: Family trip', exact: true })).toContainText('Family');
    expect(errors).toEqual([]);
  });
}