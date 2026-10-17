import { test, expect } from '@playwright/test';

for (const viewport of [{ width: 1440, height: 1000 }, { width: 390, height: 844 }]) {
  test(`recurring completion retains history and the anchored rule at ${viewport.width}px`, async ({ page, request }, testInfo) => {
    await page.setViewportSize(viewport);
    const username = `recurrence_${Date.now()}_${viewport.width}`;
    const password = 'DevelopmentOnly123!';
    const title = `Routine ${username}`;
    const account = await request.post('/api/v1/auth/register', {
      data: { username, password, display_name: 'Recurrence QA' },
    });
    expect(account.status(), 'Run against a test database with self-registration enabled').toBe(201);

    await page.goto('/login');
    await expect(page.getByRole('link', { name: 'Register', exact: true })).toBeVisible();
    await page.locator('input[name="username"]').fill(username);
    await page.locator('input[name="password"]').fill(password);
    await page.getByRole('button', { name: 'Sign In', exact: true }).click();
    await expect(page).toHaveURL(/\/calendar$/);
    await page.goto('/tasks');
    await page.getByRole('button', { name: '+ New task', exact: true }).click();
    await page.getByRole('textbox', { name: 'Task title', exact: true }).fill(title);
    const yesterday = new Date();
    yesterday.setUTCDate(yesterday.getUTCDate() - 1);
    const originalDate = yesterday.toISOString().slice(0, 10);
    await page.locator('input[type="date"]').fill(originalDate);
    await page.locator('input[type="time"]').fill('09:30');
    await page.getByRole('checkbox', { name: 'Repeat', exact: true }).check();
    const recurrence = page.getByRole('combobox').filter({ has: page.getByRole('option', { name: 'Daily', exact: true }) });
    await recurrence.selectOption({ label: 'Daily' });
    await page.getByRole('button', { name: 'Create', exact: true }).click();
    await expect(page.getByRole('heading', { name: 'New task', exact: true })).toBeHidden();

    await page.getByText(title, { exact: true }).click();
    await expect(page.locator('input[type="date"]').first()).toHaveValue(originalDate);
    await page.getByRole('combobox').filter({ has: page.getByRole('option', { name: 'Done', exact: true }) }).selectOption({ label: 'Done' });
    const completedResponse = page.waitForResponse(response => response.request().method() === 'PATCH' && response.url().includes('/api/v1/tasks/'));
    await page.getByRole('button', { name: 'Save', exact: true }).click();
    const completed = (await (await completedResponse).json()).data;
    expect(completed.status).toBe('done');
    const tomorrow = new Date();
    tomorrow.setUTCDate(tomorrow.getUTCDate() + 1);
    const nextDate = tomorrow.toISOString().slice(0, 10);
    expect(completed.next_task.due_date.slice(0, 10)).toBe(nextDate);
    expect(completed.next_task.status).toBe('open');
    await expect(page.getByRole('heading', { name: /^open 1$/i })).toBeVisible();
    await expect(page.getByRole('heading', { name: /^done 1$/i })).toBeVisible();
    await expect(page.getByText(title, { exact: true })).toHaveCount(2);

    await page.getByRole('button').filter({ has: page.getByText(title, { exact: true }) }).first().click();
    await expect(page.locator('input[type="date"]').first()).toHaveValue(nextDate);
    await expect(recurrence).toHaveValue('daily');
    await page.screenshot({ path: testInfo.outputPath('recurring-editor.png'), fullPage: true });
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    await page.getByRole('button', { name: 'Save', exact: true }).click();
    const savedResponse = page.waitForResponse(response => response.request().method() === 'PATCH' && response.url().includes('/api/v1/tasks/'));
    await page.getByRole('button', { name: 'All tasks in the series Every past and future occurrence', exact: true }).click();
    const saved = (await (await savedResponse).json()).data;
    expect(saved.recurrence_rule).toBe(completed.next_task.recurrence_rule);
    await expect(page.getByRole('heading', { name: 'Edit task', exact: true })).toBeHidden();
  });
}