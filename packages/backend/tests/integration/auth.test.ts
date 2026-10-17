import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import type { FastifyInstance } from 'fastify';

let app: FastifyInstance;

beforeAll(async () => {
  app = await buildApp();
  await app.ready();
});

afterAll(async () => {
  await app.close();
  await closeTestDb();
});

beforeEach(async () => {
  await cleanupTestDb();
});

describe('Rate limiting', () => {
  it('does not apply an IP-wide quota to ordinary API routes', async () => {
    for (let requestCount = 0; requestCount <= 1000; requestCount += 1) {
      const response = await app.inject({
        method: 'GET',
        url: '/api/v1/calendars',
      });

      expect(response.statusCode).toBe(401);
    }
  });
});

describe('POST /api/v1/auth/register', () => {
  it('rejects registration before initial setup is completed', async () => {
    const res = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/register',
      payload: { username: 'test_user', email: 'test@example.com', password: 'Password123!', display_name: 'Test User' },
    });
    expect(res.statusCode).toBe(403);
  });

  it('registers a new user when admin enables self-registration', async () => {
    const setup = await app.inject({
      method: 'POST',
      url: '/api/v1/setup/bootstrap',
      payload: {
        username: 'admin',
        email: 'admin@example.com',
        password: 'Password123!',
        display_name: 'Admin User',
        timezone: 'UTC',
        calendar_name: 'Family',
        calendar_color: '#2E6F40',
        allow_self_registration: true,
      },
    });
    expect(setup.statusCode).toBe(201);

    const res = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/register',
      payload: { username: 'test_user', email: 'test@example.com', password: 'Password123!', display_name: 'Test User' },
    });

    expect(res.statusCode).toBe(201);
    const body = JSON.parse(res.body);
    expect(body.data.user.email).toBe('test@example.com');
    expect(body.data.access_token).toBeTruthy();
    expect(body.error).toBeNull();
  });

  it('returns conflict for duplicate username', async () => {
    await app.inject({
      method: 'POST',
      url: '/api/v1/setup/bootstrap',
      payload: {
        username: 'admin',
        email: 'admin@example.com',
        password: 'Password123!',
        display_name: 'Admin User',
        timezone: 'UTC',
        calendar_name: 'Family',
        calendar_color: '#2E6F40',
        allow_self_registration: true,
      },
    });

    const payload = { username: 'dup_user', email: 'dup@example.com', password: 'Password123!', display_name: 'Test' };
    await app.inject({ method: 'POST', url: '/api/v1/auth/register', payload });
    const res = await app.inject({ method: 'POST', url: '/api/v1/auth/register', payload });
    expect(res.statusCode).toBe(409);
  });
});

describe('POST /api/v1/setup/bootstrap', () => {
  it('creates first admin user and initial calendar', async () => {
    const res = await app.inject({
      method: 'POST',
      url: '/api/v1/setup/bootstrap',
      payload: {
        username: 'admin',
        email: 'admin@example.com',
        password: 'Password123!',
        display_name: 'Admin User',
        timezone: 'UTC',
        calendar_name: 'Family Calendar',
        calendar_color: '#2E6F40',
        allow_self_registration: false,
      },
    });

    expect(res.statusCode).toBe(201);
    const body = JSON.parse(res.body);
    expect(body.data.user.username).toBe('admin');
    expect(body.data.user.email).toBe('admin@example.com');
    expect(body.data.user.is_admin).toBe(true);
    expect(body.data.user.default_event_calendar_id).toBeTruthy();
    expect(body.data.user.default_task_calendar_id).toBe(body.data.user.default_event_calendar_id);
    expect(body.data.user.default_memo_calendar_id).toBe(body.data.user.default_event_calendar_id);
    expect(body.data.access_token).toBeTruthy();
    expect(String(res.headers['set-cookie'])).toContain('refresh_token=');
    const calendars = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${body.data.access_token}` },
    });
    expect(calendars.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ id: body.data.user.default_event_calendar_id, personal_user_id: body.data.user.id }),
    ]));
  });

  it('can only run once', async () => {
    await app.inject({
      method: 'POST',
      url: '/api/v1/setup/bootstrap',
      payload: {
        username: 'admin',
        email: 'admin@example.com',
        password: 'Password123!',
        display_name: 'Admin User',
        timezone: 'UTC',
        calendar_name: 'Family',
        calendar_color: '#2E6F40',
        allow_self_registration: false,
      },
    });

    const again = await app.inject({
      method: 'POST',
      url: '/api/v1/setup/bootstrap',
      payload: {
        username: 'admin2',
        email: 'admin2@example.com',
        password: 'Password123!',
        display_name: 'Admin User 2',
        timezone: 'UTC',
        calendar_name: 'Family 2',
        calendar_color: '#2E6F40',
        allow_self_registration: false,
      },
    });

    expect(again.statusCode).toBe(409);
  });
});

describe('Admin registration controls', () => {
  it('allows admin to enable self-registration, list users, create users, and reset passwords', async () => {
    const setup = await app.inject({
      method: 'POST',
      url: '/api/v1/setup/bootstrap',
      payload: {
        username: 'admin',
        email: 'admin@example.com',
        password: 'Password123!',
        display_name: 'Admin User',
        timezone: 'UTC',
        calendar_name: 'Family',
        calendar_color: '#2E6F40',
        allow_self_registration: false,
      },
    });

    const adminAccessToken = JSON.parse(setup.body).data.access_token as string;

    const blockedRegister = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/register',
      payload: { username: 'blocked_user', email: 'blocked@example.com', password: 'Password123!', display_name: 'Blocked User' },
    });
    expect(blockedRegister.statusCode).toBe(403);

    const createUser = await app.inject({
      method: 'POST',
      url: '/api/v1/admin/users',
      headers: { authorization: `Bearer ${adminAccessToken}` },
      payload: { username: 'created_user', email: 'created@example.com', password: 'Password123!', display_name: 'Created User', timezone: 'UTC' },
    });
    expect(createUser.statusCode).toBe(201);

    const createdUser = JSON.parse(createUser.body).data;

    const listUsers = await app.inject({
      method: 'GET',
      url: '/api/v1/admin/users',
      headers: { authorization: `Bearer ${adminAccessToken}` },
    });
    expect(listUsers.statusCode).toBe(200);
    const listed = JSON.parse(listUsers.body).data.items as Array<{ username: string; email: string | null }>;
    expect(listed.some((u) => u.username === 'created_user')).toBe(true);

    const resetPassword = await app.inject({
      method: 'POST',
      url: `/api/v1/admin/users/${createdUser.id}/reset-password`,
      headers: { authorization: `Bearer ${adminAccessToken}` },
      payload: { password: 'ResetPassword123!' },
    });
    expect(resetPassword.statusCode).toBe(200);

    const loginWithOldPassword = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/login',
      payload: { username: 'created_user', password: 'Password123!' },
    });
    expect(loginWithOldPassword.statusCode).toBe(401);

    const loginWithNewPassword = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/login',
      payload: { username: 'created_user', password: 'ResetPassword123!' },
    });
    expect(loginWithNewPassword.statusCode).toBe(200);

    const toggle = await app.inject({
      method: 'PATCH',
      url: '/api/v1/admin/settings',
      headers: { authorization: `Bearer ${adminAccessToken}` },
      payload: { allow_self_registration: true },
    });
    expect(toggle.statusCode).toBe(200);

    const allowedRegister = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/register',
      payload: { username: 'new_user', email: 'new@example.com', password: 'Password123!', display_name: 'New User' },
    });
    expect(allowedRegister.statusCode).toBe(201);
  });

  it('deletes an existing user, removes owned objects, and transfers shared-calendar events to the oldest owner', async () => {
    const sql = getTestDb();
    const setup = await app.inject({
      method: 'POST',
      url: '/api/v1/setup/bootstrap',
      payload: {
        username: 'admin',
        email: 'admin@example.com',
        password: 'Password123!',
        display_name: 'Admin User',
        timezone: 'UTC',
        calendar_name: 'Family',
        calendar_color: '#2E6F40',
        allow_self_registration: false,
      },
    });
    const adminAccessToken = JSON.parse(setup.body).data.access_token as string;

    const oldestOwner = await createTestUser({ username: 'oldest_owner', display_name: 'Oldest Owner' });
    const secondOwner = await createTestUser({ username: 'second_owner', display_name: 'Second Owner' });
    const target = await createTestUser({ username: 'delete_target', display_name: 'Delete Target' });
    const [targetPersonalCalendar] = await sql<{ id: string }[]>`
      SELECT id FROM calendars WHERE personal_user_id = ${target.id}
    `;

    const [sharedCalendar] = await sql<{ id: string }[]>`
      INSERT INTO calendars (owner_id, name, color, is_default, default_event_duration_minutes, default_event_start_hour)
      VALUES (${oldestOwner.id}, 'Shared Calendar', '#2E6F40', FALSE, 60, 12)
      RETURNING id
    `;
    const [privateCalendar] = await sql<{ id: string }[]>`
      INSERT INTO calendars (owner_id, name, color, is_default, default_event_duration_minutes, default_event_start_hour)
      VALUES (${target.id}, 'Private Calendar', '#2E6F40', FALSE, 60, 12)
      RETURNING id
    `;

    const oldestOwnerAcceptedAt = new Date('2026-01-01T08:00:00.000Z');
    const secondOwnerAcceptedAt = new Date('2026-01-02T08:00:00.000Z');
    const targetAcceptedAt = new Date('2026-01-03T08:00:00.000Z');

    await sql`
      INSERT INTO calendar_members (calendar_id, user_id, role, invited_at, accepted_at, created_at, updated_at)
      VALUES
        (${sharedCalendar.id}, ${oldestOwner.id}, 'owner', ${oldestOwnerAcceptedAt}, ${oldestOwnerAcceptedAt}, ${oldestOwnerAcceptedAt}, ${oldestOwnerAcceptedAt}),
        (${sharedCalendar.id}, ${secondOwner.id}, 'owner', ${secondOwnerAcceptedAt}, ${secondOwnerAcceptedAt}, ${secondOwnerAcceptedAt}, ${secondOwnerAcceptedAt}),
        (${sharedCalendar.id}, ${target.id}, 'member', ${targetAcceptedAt}, ${targetAcceptedAt}, ${targetAcceptedAt}, ${targetAcceptedAt}),
        (${privateCalendar.id}, ${target.id}, 'owner', ${targetAcceptedAt}, ${targetAcceptedAt}, ${targetAcceptedAt}, ${targetAcceptedAt})
    `;

    const [sharedEvent] = await sql<{ id: string }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at)
      VALUES (
        ${sharedCalendar.id},
        ${target.id},
        'Shared Event By Target',
        ${new Date('2026-06-01T09:00:00.000Z')},
        ${new Date('2026-06-01T10:00:00.000Z')}
      )
      RETURNING id
    `;
    await sql`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at)
      VALUES (
        ${privateCalendar.id},
        ${target.id},
        'Private Event By Target',
        ${new Date('2026-06-02T09:00:00.000Z')},
        ${new Date('2026-06-02T10:00:00.000Z')}
      )
    `;

    const removeUser = await app.inject({
      method: 'DELETE',
      url: `/api/v1/admin/users/${target.id}`,
      headers: { authorization: `Bearer ${adminAccessToken}` },
    });

    expect(removeUser.statusCode).toBe(200);

    const targetRows = await sql<{ id: string }[]>`SELECT id FROM users WHERE id = ${target.id}`;
    expect(targetRows).toHaveLength(0);
    const deletedPersonalCalendar = await sql<{ id: string }[]>`
      SELECT id FROM calendars WHERE id = ${targetPersonalCalendar.id}
    `;
    expect(deletedPersonalCalendar).toHaveLength(0);

    const sharedEventRows = await sql<{ created_by: string }[]>`
      SELECT created_by FROM events WHERE id = ${sharedEvent.id}
    `;
    expect(sharedEventRows).toHaveLength(1);
    expect(sharedEventRows[0].created_by).toBe(oldestOwner.id);

    const privateCalendarRows = await sql<{ id: string }[]>`
      SELECT id FROM calendars WHERE id = ${privateCalendar.id}
    `;
    expect(privateCalendarRows).toHaveLength(0);

    const remainingTargetMemberships = await sql<{ id: string }[]>`
      SELECT id FROM calendar_members WHERE user_id = ${target.id}
    `;
    expect(remainingTargetMemberships).toHaveLength(0);
  });

  it('prevents deleting the last admin user', async () => {
    const setup = await app.inject({
      method: 'POST',
      url: '/api/v1/setup/bootstrap',
      payload: {
        username: 'admin',
        email: 'admin@example.com',
        password: 'Password123!',
        display_name: 'Admin User',
        timezone: 'UTC',
        calendar_name: 'Family',
        calendar_color: '#2E6F40',
        allow_self_registration: false,
      },
    });
    const adminAccessToken = JSON.parse(setup.body).data.access_token as string;
    const adminId = JSON.parse(setup.body).data.user.id as string;

    const removeAdmin = await app.inject({
      method: 'DELETE',
      url: `/api/v1/admin/users/${adminId}`,
      headers: { authorization: `Bearer ${adminAccessToken}` },
    });

    expect(removeAdmin.statusCode).toBe(409);
    const body = JSON.parse(removeAdmin.body);
    expect(body.error?.message).toBe('Cannot delete the last admin user');
  });
});

describe('POST /api/v1/auth/login', () => {
  it('logs in with valid credentials', async () => {
    await createTestUser({ username: 'login_user', email: 'login@example.com', password: 'Password123!', display_name: 'Login User' });
    const res = await app.inject({
      method: 'POST', url: '/api/v1/auth/login',
      payload: { username: 'login_user', password: 'Password123!' },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.access_token).toBeTruthy();
  });

  it('logs in with a valid email address', async () => {
    await createTestUser({ username: 'email_login_user', email: 'email-login@example.com', password: 'Password123!', display_name: 'Email Login User' });
    const res = await app.inject({
      method: 'POST', url: '/api/v1/auth/login',
      payload: { username: 'email-login@example.com', password: 'Password123!' },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.user.username).toBe('email_login_user');
    expect(body.data.access_token).toBeTruthy();
  });

  it('returns 401 for invalid credentials', async () => {
    const res = await app.inject({
      method: 'POST', url: '/api/v1/auth/login',
      payload: { username: 'nope_user', password: 'wrong' },
    });
    expect(res.statusCode).toBe(401);
  });
});


describe("POST /api/v1/auth/logout", () => {
  it("clears the refresh cookie on the same root path used to set it", async () => {
    await createTestUser({ username: 'logout_user', email: 'logout@example.com', password: 'Password123!', display_name: 'Logout User' });

    const login = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/login',
      payload: { username: 'logout_user', password: 'Password123!' },
    });

    const body = JSON.parse(login.body).data;
    const setCookie = String(login.headers['set-cookie']);
    const refreshCookie = setCookie.split(";")[0];

    const logout = await app.inject({
      method: "POST",
      url: "/api/v1/auth/logout",
      headers: {
        authorization: ["Bearer", body.access_token].join(" "),
        cookie: refreshCookie,
      },
    });

    expect(logout.statusCode).toBe(200);
    expect(String(logout.headers["set-cookie"])).toContain("Path=/");
  });

  it("revokes the refresh token without requiring an access token", async () => {
    await createTestUser({ username: 'logout_noauth', email: 'logout-noauth@example.com', password: 'Password123!', display_name: 'Logout User' });

    const login = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/login',
      payload: { username: 'logout_noauth', password: 'Password123!' },
    });
    const refreshCookie = String(login.headers['set-cookie']).split(';')[0];

    // No Authorization header — possession of the refresh token is enough.
    const logout = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/logout',
      headers: { cookie: refreshCookie },
    });
    expect(logout.statusCode).toBe(200);

    // The revoked token must no longer be usable for refresh.
    const refresh = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/refresh',
      headers: { cookie: refreshCookie },
    });
    expect(refresh.statusCode).toBe(401);
  });
});

describe('Native client token flow (x-timeleaf-client: native)', () => {
  it('returns the refresh token in the login body instead of a cookie', async () => {
    await createTestUser({ username: 'native_user', email: 'native@example.com', password: 'Password123!', display_name: 'Native User' });

    const login = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/login',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { username: 'native_user', password: 'Password123!' },
    });

    expect(login.statusCode).toBe(200);
    const body = JSON.parse(login.body).data;
    expect(body.access_token).toBeTruthy();
    expect(body.refresh_token).toBeTruthy();
    expect(login.headers['set-cookie']).toBeUndefined();
  });

  it('rotates the refresh token via request body and returns the new one', async () => {
    await createTestUser({ username: 'native_refresh', email: 'native-refresh@example.com', password: 'Password123!', display_name: 'Native User' });

    const login = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/login',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { username: 'native_refresh', password: 'Password123!' },
    });
    const { refresh_token: initialToken } = JSON.parse(login.body).data;

    const refresh = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/refresh',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { refresh_token: initialToken },
    });

    expect(refresh.statusCode).toBe(200);
    const refreshed = JSON.parse(refresh.body).data;
    expect(refreshed.access_token).toBeTruthy();
    expect(refreshed.refresh_token).toBeTruthy();
    expect(refreshed.refresh_token).not.toBe(initialToken);
    expect(refresh.headers['set-cookie']).toBeUndefined();
  });

  it('revokes a body-supplied refresh token on logout', async () => {
    await createTestUser({ username: 'native_logout', email: 'native-logout@example.com', password: 'Password123!', display_name: 'Native User' });

    const login = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/login',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { username: 'native_logout', password: 'Password123!' },
    });
    const { refresh_token: refreshToken } = JSON.parse(login.body).data;

    const logout = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/logout',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { refresh_token: refreshToken },
    });
    expect(logout.statusCode).toBe(200);

    const refresh = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/refresh',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { refresh_token: refreshToken },
    });
    expect(refresh.statusCode).toBe(401);
  });
});

describe('Refresh token rotation', () => {
  async function loginNative(username: string) {
    await createTestUser({ username, email: `${username}@example.com`, password: 'Password123!', display_name: 'Rotation User' });
    const login = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/login',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { username, password: 'Password123!' },
    });
    return JSON.parse(login.body).data as { refresh_token: string };
  }

  it('tolerates concurrent reuse of a just-rotated token (grace period)', async () => {
    const { refresh_token: tokenA } = await loginNative('rotation_grace');

    const first = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/refresh',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { refresh_token: tokenA },
    });
    expect(first.statusCode).toBe(200);
    const { refresh_token: tokenB } = JSON.parse(first.body).data;

    // Second tab / racing request replays tokenA right after rotation.
    const replay = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/refresh',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { refresh_token: tokenA },
    });
    expect(replay.statusCode).toBe(200);

    // The family must not have been revoked: tokenB still works.
    const followUp = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/refresh',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { refresh_token: tokenB },
    });
    expect(followUp.statusCode).toBe(200);
  });

  it('revokes the whole family when a token is replayed after the grace period', async () => {
    const { refresh_token: tokenA } = await loginNative('rotation_replay');

    const first = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/refresh',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { refresh_token: tokenA },
    });
    expect(first.statusCode).toBe(200);
    const { refresh_token: tokenB } = JSON.parse(first.body).data;

    // Age the rotation beyond the grace window.
    const sql = getTestDb();
    await sql`
      UPDATE refresh_tokens
      SET revoked_at = now() - interval '60 seconds'
      WHERE revoked_at IS NOT NULL
    `;

    const replay = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/refresh',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { refresh_token: tokenA },
    });
    expect(replay.statusCode).toBe(401);

    // Reuse detection must have revoked the successor as well.
    const followUp = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/refresh',
      headers: { 'x-timeleaf-client': 'native' },
      payload: { refresh_token: tokenB },
    });
    expect(followUp.statusCode).toBe(401);
  });
});
