import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb } from '../helpers/db.js';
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
    expect(body.data.access_token).toBeTruthy();
    expect(String(res.headers['set-cookie'])).toContain('refresh_token=');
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
});
