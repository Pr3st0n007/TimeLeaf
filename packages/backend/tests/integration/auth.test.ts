import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb } from '../helpers/db.js';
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
  it('registers a new user', async () => {
    const res = await app.inject({
      method: 'POST',
      url: '/api/v1/auth/register',
      payload: { email: 'test@example.com', password: 'Password123!', display_name: 'Test User' },
    });
    expect(res.statusCode).toBe(201);
    const body = JSON.parse(res.body);
    expect(body.data.user.email).toBe('test@example.com');
    expect(body.data.access_token).toBeTruthy();
    expect(body.error).toBeNull();
  });

  it('returns conflict for duplicate email', async () => {
    const payload = { email: 'dup@example.com', password: 'Password123!', display_name: 'Test' };
    await app.inject({ method: 'POST', url: '/api/v1/auth/register', payload });
    const res = await app.inject({ method: 'POST', url: '/api/v1/auth/register', payload });
    expect(res.statusCode).toBe(409);
  });
});

describe('POST /api/v1/auth/login', () => {
  it('logs in with valid credentials', async () => {
    await app.inject({
      method: 'POST', url: '/api/v1/auth/register',
      payload: { email: 'login@example.com', password: 'Password123!', display_name: 'Login User' },
    });
    const res = await app.inject({
      method: 'POST', url: '/api/v1/auth/login',
      payload: { email: 'login@example.com', password: 'Password123!' },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.access_token).toBeTruthy();
  });

  it('returns 401 for invalid credentials', async () => {
    const res = await app.inject({
      method: 'POST', url: '/api/v1/auth/login',
      payload: { email: 'nope@example.com', password: 'wrong' },
    });
    expect(res.statusCode).toBe(401);
  });
});


describe("POST /api/v1/auth/logout", () => {
  it("clears the refresh cookie on the same root path used to set it", async () => {
    const register = await app.inject({
      method: "POST",
      url: "/api/v1/auth/register",
      payload: { email: "logout@example.com", password: "Password123!", display_name: "Logout User" },
    });
    const body = JSON.parse(register.body).data;
    const setCookie = String(register.headers["set-cookie"]);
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
