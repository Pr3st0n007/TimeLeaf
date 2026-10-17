import { test, expect, type Page } from '@playwright/test';

async function signIn(page: Page, username: string, password: string) {
  await page.goto('/login');
  await page.locator('input[name="username"]').fill(username);
  await page.locator('input[name="password"]').fill(password);
  await page.getByRole('button', { name: 'Sign In', exact: true }).click();
  await expect(page).toHaveURL(/\/calendar$/, { timeout: 15_000 });
}

for (const viewport of [{ width: 1440, height: 1000 }, { width: 390, height: 844 }]) {
  test(`managed profiles, private groups and deduplicated participation at ${viewport.width}px`, async ({ page, request, browser, baseURL }, testInfo) => {
    test.setTimeout(120_000);
    await page.setViewportSize(viewport);
    const suffix = `${Date.now()}_${viewport.width}`;
    const username = `people_${suffix}`;
    const profileUsername = `profile_${suffix}`;
    const guestUsername = `guest_${suffix}`;
    const guestName = `Guest ${viewport.width}`;
    const password = 'DevelopmentOnly123!';
    const name = `Organizer ${viewport.width}`;
    const profileName = `Managed ${viewport.width}`;
    const groupName = `Team ${suffix}`;
    const calendarName = `Games ${suffix}`;
    const title = `Shared match ${suffix}`;
    const status = await (await request.get('/api/v1/setup/status')).json();
    const account = { username, password, display_name: name };
    const created = status.data.needs_setup
      ? await request.post('/api/v1/setup/bootstrap', { data: { ...account, calendar_name: 'Personal', allow_self_registration: true } })
      : await request.post('/api/v1/auth/register', { data: account });
    expect(created.status(), 'Run against a fresh development database or enable self-registration').toBe(201);
    const guest = await request.post('/api/v1/auth/register', { data: { username: guestUsername, password, display_name: guestName } });
    expect(guest.status()).toBe(201);
    await signIn(page, username, password);
    await page.goto('/settings');
    const peopleTab = page.getByRole('tab', { name: 'People and groups', exact: true });
    await expect(page.getByRole('tab', { name: 'Account', exact: true })).toHaveAttribute('aria-selected', 'true');
    await expect(page.getByRole('tabpanel')).toHaveCount(1);
    await peopleTab.click();
    await expect(peopleTab).toHaveAttribute('aria-selected', 'true');
    await expect(page).toHaveURL(/#people-settings$/);
    await expect(page.getByRole('tab', { name: 'Admin', exact: true })).toHaveCount(status.data.needs_setup ? 1 : 0);
    await peopleTab.press('ArrowRight');
    await expect(page.getByRole('tab', { name: 'Calendars', exact: true })).toBeFocused();
    await expect(page.getByRole('tabpanel')).toHaveCount(1);
    await page.getByRole('tab', { name: 'Calendars', exact: true }).press('Home');
    await expect(page.getByRole('tab', { name: 'Account', exact: true })).toBeFocused();
    await peopleTab.click();
    const settings = page.getByRole('region', { name: 'People, groups and privacy', exact: true });
    const selectedGroup = settings.getByRole('region', { name: 'Selected group', exact: true });
    await expect(settings.getByRole('button', { name: 'Delete profile', exact: true })).toBeHidden();

    await page.getByRole('textbox', { name: 'New person name', exact: true }).fill(profileName);
    await page.getByRole('button', { name: 'Create profile', exact: true }).click();
    await expect(page.getByRole('combobox', { name: 'Manage profile', exact: true })).toContainText(`${profileName} (no login)`);
    await page.getByRole('textbox', { name: 'New group name', exact: true }).fill(groupName);
    await page.getByRole('button', { name: 'Create group', exact: true }).click();
    await expect(settings.getByRole('button', { name: groupName, exact: true })).toHaveAttribute('aria-pressed', 'true');
    await expect(selectedGroup.getByRole('combobox', { name: `Group role for ${name}`, exact: true })).toBeDisabled();
    await expect(selectedGroup.getByRole('button', { name: 'Leave', exact: true })).toBeDisabled();
    await selectedGroup.getByRole('textbox', { name: 'Group name', exact: true }).fill(`${groupName} renamed`);
    await selectedGroup.getByRole('button', { name: 'Rename group', exact: true }).click();
    await expect(selectedGroup.getByRole('heading', { name: `${groupName} renamed`, exact: true })).toBeVisible();
    await selectedGroup.getByRole('textbox', { name: 'Group name', exact: true }).fill(groupName);
    await selectedGroup.getByRole('button', { name: 'Rename group', exact: true }).click();
    await expect(selectedGroup.getByRole('heading', { name: groupName, exact: true })).toBeVisible();
    await selectedGroup.getByRole('textbox', { name: 'Invite username', exact: true }).fill(guestUsername);
    await selectedGroup.getByRole('button', { name: 'Invite', exact: true }).click();
    const invitedMember = selectedGroup.getByRole('list', { name: 'Group members', exact: true }).getByRole('listitem').filter({ hasText: guestName });
    await expect(invitedMember.getByText('Invitation pending', { exact: true })).toBeVisible();
    page.once('dialog', (dialog) => dialog.accept());
    await invitedMember.getByRole('button', { name: 'Cancel invitation', exact: true }).click();
    await expect(invitedMember).toHaveCount(0);
    await page.getByRole('combobox', { name: 'Managed group member', exact: true }).selectOption({ label: profileName });
    await page.getByRole('button', { name: 'Add member', exact: true }).click();
    await expect(page.getByRole('combobox', { name: `Group role for ${profileName}`, exact: true })).toHaveValue('member');
    await selectedGroup.getByRole('combobox', { name: `Group role for ${profileName}`, exact: true }).selectOption('admin');
    await expect(selectedGroup.getByRole('combobox', { name: `Group role for ${name}`, exact: true })).toBeEnabled();
    await selectedGroup.getByRole('combobox', { name: `Group role for ${profileName}`, exact: true }).selectOption('member');
    await expect(selectedGroup.getByRole('combobox', { name: `Group role for ${name}`, exact: true })).toBeDisabled();

    const temporaryProfile = `Temporary ${suffix}`;
    await settings.getByRole('textbox', { name: 'New person name', exact: true }).fill(temporaryProfile);
    await settings.getByRole('button', { name: 'Create profile', exact: true }).click();
    await expect(settings.getByRole('textbox', { name: 'Profile name', exact: true })).toHaveValue(temporaryProfile);
    await settings.getByRole('textbox', { name: 'Profile name', exact: true }).fill(`${temporaryProfile} renamed`);
    await settings.getByRole('button', { name: 'Rename profile', exact: true }).click();
    await expect(settings.getByRole('heading', { name: `${temporaryProfile} renamed`, exact: true })).toBeVisible();
    await settings.getByRole('textbox', { name: 'Profile username', exact: true }).fill('unsaved_username');
    page.once('dialog', (dialog) => dialog.dismiss());
    await settings.getByRole('button', { name: 'Delete profile', exact: true }).click();
    await expect(settings.getByRole('heading', { name: `${temporaryProfile} renamed`, exact: true })).toBeVisible();
    page.once('dialog', (dialog) => dialog.accept());
    await settings.getByRole('button', { name: 'Delete profile', exact: true }).click();
    await expect(settings.getByRole('combobox', { name: 'Manage profile', exact: true })).not.toContainText(temporaryProfile);
    await settings.getByRole('combobox', { name: 'Manage profile', exact: true }).selectOption({ label: `${profileName} (no login)` });
    await expect(settings.getByRole('textbox', { name: 'Profile username', exact: true })).toHaveValue('');

    const temporaryGroup = `Temporary group ${suffix}`;
    await settings.getByRole('textbox', { name: 'New group name', exact: true }).fill(temporaryGroup);
    await settings.getByRole('button', { name: 'Create group', exact: true }).click();
    await expect(settings.getByRole('button', { name: temporaryGroup, exact: true })).toHaveAttribute('aria-pressed', 'true');
    await selectedGroup.getByRole('textbox', { name: 'Invite username', exact: true }).fill('unsaved_invitation');
    await settings.getByRole('button', { name: groupName, exact: true }).click();
    await expect(selectedGroup.getByRole('textbox', { name: 'Invite username', exact: true })).toHaveValue('');
    await settings.getByRole('button', { name: temporaryGroup, exact: true }).click();
    page.once('dialog', (dialog) => dialog.dismiss());
    await selectedGroup.getByRole('button', { name: 'Delete group', exact: true }).click();
    await expect(selectedGroup.getByRole('heading', { name: temporaryGroup, exact: true })).toBeVisible();
    page.once('dialog', (dialog) => dialog.accept());
    await selectedGroup.getByRole('button', { name: 'Delete group', exact: true }).click();
    await expect(settings.getByRole('button', { name: temporaryGroup, exact: true })).toHaveCount(0);
    await expect(settings.getByRole('button', { name: groupName, exact: true })).toHaveAttribute('aria-pressed', 'true');
    await page.getByRole('tab', { name: 'Calendars', exact: true }).click();
    await expect(settings).toBeHidden();
    await page.getByRole('combobox', { name: 'Owner', exact: true }).selectOption({ label: groupName });
    await page.getByRole('textbox', { name: 'Calendar name', exact: true }).fill(calendarName);
    await page.getByRole('button', { name: 'Create calendar', exact: true }).click();
    await expect(page.getByRole('region', { name: 'Calendar settings', exact: true }).getByText(calendarName, { exact: true })).toBeVisible();
    await peopleTab.click();
    await expect(page.getByRole('tabpanel')).toHaveCount(1);
    await expect(settings.getByText(calendarName, { exact: true })).toBeVisible();
    await settings.screenshot({ path: testInfo.outputPath('people-settings.png') });
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    if (viewport.width < 768) expect(await page.getByRole('main').evaluate((element) => element.clientWidth)).toBeGreaterThan(350);

    await page.goto('/calendar');
    await page.getByRole('button', { name: '+ New Event', exact: true }).click();
    const editor = page.getByRole('dialog', { name: 'Create Event', exact: true });
    await editor.getByRole('textbox', { name: 'Event title', exact: true }).fill(title);
    await editor.getByRole('combobox').first().selectOption({ label: calendarName });
    await editor.getByRole('button', { name: 'Add current group members', exact: true }).click();
    await editor.getByRole('textbox', { name: 'Optional description', exact: true }).fill('Confidential team notes');
    await editor.getByRole('button', { name: 'Create', exact: true }).click();
    await expect(editor).toBeHidden();
    const people = page.getByRole('group', { name: 'People', exact: true });
    await people.getByRole('checkbox', { name: profileName, exact: true }).check();
    await page.getByRole('combobox', { name: 'People match', exact: true }).selectOption('all');
    await expect(page.getByText(title, { exact: true })).toHaveCount(1);
    await page.getByText(title, { exact: true }).click();
    const details = page.getByRole('dialog', { name: `Event details: ${title}`, exact: true });
    await details.getByRole('combobox', { name: `Attendance for ${profileName}`, exact: true }).selectOption('accepted');
    await expect(details.getByRole('combobox', { name: `Attendance for ${profileName}`, exact: true })).toHaveValue('accepted');
    await details.getByRole('textbox', { name: 'Private note', exact: true }).fill('Organizer private note');
    await details.getByRole('button', { name: 'Save private note', exact: true }).click();
    await details.getByRole('combobox', { name: `Event visibility for ${profileName}`, exact: true }).selectOption('busy');
    await expect(details.getByRole('combobox', { name: `Event visibility for ${profileName}`, exact: true })).toHaveValue('busy');
    await details.getByRole('button', { name: 'Close event details', exact: true }).click();

    await page.goto('/settings#people-settings');
    await expect(peopleTab).toHaveAttribute('aria-selected', 'true');
    await expect(settings.getByRole('button', { name: groupName, exact: true })).toHaveAttribute('aria-pressed', 'true');
    await page.getByRole('combobox', { name: 'Manage profile', exact: true }).selectOption({ label: `${profileName} (no login)` });
    await page.getByRole('textbox', { name: 'Profile username', exact: true }).fill(profileUsername);
    await page.getByLabel('Profile password', { exact: true }).fill(password);
    await page.getByRole('button', { name: 'Activate login', exact: true }).click();
    await expect(page.getByRole('combobox', { name: 'Manage profile', exact: true })).not.toContainText('(no login)');
    await expect(settings.getByRole('button', { name: 'Rename profile', exact: true })).toBeHidden();
    await expect(settings.getByRole('button', { name: 'Delete profile', exact: true })).toBeHidden();

    const participantContext = await browser.newContext({ baseURL, viewport });
    try {
      const participant = await participantContext.newPage();
      await signIn(participant, profileUsername, password);
      await expect(participant.getByText(title, { exact: true })).toHaveCount(1);
      await participant.getByText(title, { exact: true }).click();
      const limited = participant.getByRole('dialog', { name: `Event details: ${title}`, exact: true });
      await expect(limited).toBeVisible();
      await expect(limited.getByRole('button', { name: 'Edit', exact: true })).toBeHidden();
      await expect(limited.getByText('Confidential team notes', { exact: true })).toBeHidden();
      await expect(limited.getByRole('textbox', { name: 'Private note', exact: true })).toHaveValue('');
      await expect(limited.getByRole('heading', { name: 'Comments', exact: true })).toBeHidden();
      await participant.screenshot({ path: testInfo.outputPath('limited-participant.png'), fullPage: true });
      expect(await participant.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
      await participant.goto('/settings');
      await expect(participant.getByRole('tab', { name: 'Admin', exact: true })).toHaveCount(0);
      await participant.getByRole('tab', { name: 'People and groups', exact: true }).click();
      const participantSettings = participant.getByRole('region', { name: 'People, groups and privacy', exact: true });
      await expect(participantSettings.getByRole('button', { name: 'Delete group', exact: true })).toBeHidden();
      await expect(participantSettings.getByRole('button', { name: 'Rename group', exact: true })).toBeHidden();
      participant.once('dialog', (dialog) => dialog.accept());
      await participantSettings.getByRole('button', { name: 'Leave', exact: true }).click();
      await expect(participantSettings.getByRole('button', { name: groupName, exact: true })).toHaveCount(0);
    } finally {
      await participantContext.close();
    }
  });
}