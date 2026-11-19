import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { readFileSync } from 'node:fs';
import path from 'node:path';
import FormData from 'form-data';
import sharp from 'sharp';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { createAndLoginTestUser, loginAndGetToken } from '../helpers/auth.js';
import type { FastifyInstance } from 'fastify';

let app: FastifyInstance;
const malformedJpegFixture = Buffer.from(
  '/9j/2wBDAAUDBAQEAwUEBAQFBQUGBwwIBwcHBw8LCwkMEQ8SEhEPERETFhwXExQaFRERGCEYGh0dHx8fExciJCIeJBweHx7/2wBDAQUFBQcGBw4ICA4eFBEUHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh7/wAARCAABAAEDASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAX/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/8QAFAEBAAAAAAAAAAAAAAAAAAAABv/EABQRAQAAAAAAAAAAAAAAAAAAAAD/2gAMAwEAAhEDEQA/AI4BWNP/2Q==',
  'base64',
);
let tinyJpeg: Buffer;

function uploadAvatar(token: string, image: Buffer, mimeType = 'image/jpeg') {
  const form = new FormData();
  form.append('file', image, { filename: 'avatar.jpg', contentType: mimeType });
  return app.inject({
    method: 'PUT',
    url: '/api/v1/users/me/avatar',
    headers: { authorization: ['Bearer', token].join(' '), ...form.getHeaders() },
    payload: form.getBuffer(),
  });
}

beforeAll(async () => {
  tinyJpeg = await sharp({
    create: { width: 1, height: 1, channels: 3, background: { r: 80, g: 120, b: 160 } },
  }).jpeg({ quality: 85 }).toBuffer();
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

describe('GET /api/v1/users/me', () => {
  it('returns current user profile', async () => {
    const { user, accessToken: token } = await createAndLoginTestUser(app, {
      email: 'me@example.com',
      display_name: 'me',
    });
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.email).toBe('me@example.com');
    expect(body.data.password_hash).toBeUndefined();
    expect(body.data.default_event_calendar_id).toBeTruthy();
    expect(body.data.german_state).toBeNull();
    expect(body.data.public_holidays_enabled).toBe(true);
    expect(body.data.default_task_calendar_id).toBe(body.data.default_event_calendar_id);
    expect(body.data.default_memo_calendar_id).toBe(body.data.default_event_calendar_id);
    const calendars = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(calendars.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({
        id: body.data.default_event_calendar_id,
        personal_user_id: user.id,
        name: "me's Calendar",
      }),
    ]));
  });

  it('returns 401 without token', async () => {
    const res = await app.inject({ method: 'GET', url: '/api/v1/users/me' });
    expect(res.statusCode).toBe(401);
  });
});

describe('PATCH /api/v1/users/me', () => {
  it('updates display name and timezone', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'patch@example.com',
      display_name: 'patch',
    });
    const res = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
      payload: { display_name: 'Updated Name', timezone: 'Europe/Berlin' },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.display_name).toBe('Updated Name');
    expect(body.data.timezone).toBe('Europe/Berlin');
    const calendars = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(calendars.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ name: "patch's Calendar" }),
    ]));
  });

  it('round-trips date_format, time_format and week_start', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'fmt@example.com',
      display_name: 'fmt',
    });
    // Defaults
    const me = await app.inject({
      method: 'GET',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
    });
    const meBody = JSON.parse(me.body);
    expect(meBody.data.date_format).toBe('auto');
    expect(meBody.data.time_format).toBe('auto');
    expect(meBody.data.week_start).toBe(1);

    const res = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
      payload: { date_format: 'eu_dot', time_format: 'h24', week_start: 0 },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.date_format).toBe('eu_dot');
    expect(body.data.time_format).toBe('h24');
    expect(body.data.week_start).toBe(0);
  });

  it('accepts Saturday (6) as week_start and round-trips holiday preferences', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'sat@example.com',
      display_name: 'sat',
    });

    const { accessToken: holidayToken } = await createAndLoginTestUser(app, {
      email: 'holidays@example.com',
      display_name: 'holidays',
    });
    const holidayResponse = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: ['Bearer', holidayToken].join(' ') },
      payload: { german_state: 'BE', public_holidays_enabled: false },
    });
    expect(holidayResponse.statusCode).toBe(200);
    expect(holidayResponse.json().data).toMatchObject({ german_state: 'BE', public_holidays_enabled: false });

    const cleared = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: ['Bearer', holidayToken].join(' ') },
      payload: { german_state: '' },
    });
    expect(cleared.statusCode).toBe(200);
    expect(cleared.json().data.german_state).toBeNull();
    expect(cleared.json().data.public_holidays_enabled).toBe(false);
    const res = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
      payload: { week_start: 6 },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.week_start).toBe(6);
  });

  it('rejects invalid date_format', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'badfmt@example.com',
      display_name: 'badfmt',
    });
    const res = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
      payload: { date_format: 'not-a-format' },
    });
    expect(res.statusCode).toBe(422);
  });
});

describe('GET /api/v1/users/search', () => {
  it('searches users by display name', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'search@example.com',
      display_name: 'search',
    });
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/users/search?query=search',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.items).toBeInstanceOf(Array);
    expect(body.data.items.some((u: { email: string }) => u.email === 'search@example.com')).toBe(true);
  });

  it('returns 422 for too short query', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'short@example.com',
      display_name: 'short',
    });
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/users/search?query=a',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(422);
  });

  it("treats percent, underscore, and the escape character as literal search input", async () => {
    const searcher = await createTestUser({ display_name: "Search User" });
    const matching = await createTestUser({ display_name: "literal%_\\name" });
    await getTestDb()`INSERT INTO person_shares (person_id, recipient_id, visibility) VALUES (${matching.id}, ${searcher.id}, 'title')`;
    await createTestUser({ display_name: "literalZZname" });
    const token = await loginAndGetToken(app, searcher.username, searcher.password);

    const res = await app.inject({
      method: "GET",
      url: `/api/v1/users/search?query=${encodeURIComponent("literal%_\\")}`,
      headers: { authorization: ["Bearer", token].join(" ") },
    });

    expect(res.statusCode).toBe(200);
    const items = JSON.parse(res.body).data.items as { id: string }[];
    expect(items.map((item) => item.id)).toEqual([matching.id]);
  });

});

describe('account avatars', () => {
  it('upgrades an existing users table before accepting an avatar upload', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const sql = getTestDb();

    await sql`ALTER TABLE users DROP COLUMN avatar_data`;
    try {
      const initSql = readFileSync(
        path.resolve(process.cwd(), '../../infrastructure/postgres/init.sql'),
        'utf8',
      );
      const avatarCompatibilitySql = initSql
        .split('\n')
        .find((line) => line.trim() === 'ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_data BYTEA;');
      if (!avatarCompatibilitySql) throw new Error('Missing avatar schema compatibility statement');
      await sql.unsafe(avatarCompatibilitySql);

      const upload = await uploadAvatar(token, tinyJpeg);
      expect(upload.statusCode).toBe(200);
    } finally {
      await sql`ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_data BYTEA`;
    }
  });

  it('uploads and replaces a private JPEG, and authorizes retrieval by existing people visibility', async () => {
    const owner = await createTestUser();
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const upload = await uploadAvatar(ownerToken, tinyJpeg);

    expect(upload.statusCode).toBe(200);
    const avatarUrl = upload.json().data.avatar_url as string;
    expect(avatarUrl).toMatch(new RegExp(`/api/v1/users/${owner.id}/avatar\\?v=`));

    const profile = await app.inject({
      method: 'GET',
      url: '/api/v1/users/me',
      headers: { authorization: ['Bearer', ownerToken].join(' ') },
    });
    expect(profile.json().data.avatar_url).toBe(avatarUrl);

    const bypassUpload = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: ['Bearer', ownerToken].join(' ') },
      payload: { avatar_url: 'https://outside.example/avatar.jpg' },
    });
    expect(bypassUpload.json().data.avatar_url).toBe(avatarUrl);
    const stored = await getTestDb()<{ avatar_data: Buffer | null }[]>`
      SELECT avatar_data FROM users WHERE id = ${owner.id}
    `;
    expect(stored[0]?.avatar_data?.equals(tinyJpeg)).toBe(true);

    const ownerRead = await app.inject({
      method: 'GET',
      url: `/api/v1/users/${owner.id}/avatar`,
      headers: { authorization: ['Bearer', ownerToken].join(' ') },
    });
    expect(ownerRead.statusCode).toBe(200);
    expect(ownerRead.headers['content-type']).toContain('image/jpeg');
    expect(ownerRead.headers['cache-control']).toBe('private, no-store');
    expect(ownerRead.rawPayload.equals(tinyJpeg)).toBe(true);

    const viewer = await createTestUser();
    const viewerToken = await loginAndGetToken(app, viewer.username, viewer.password);
    const privateRead = await app.inject({
      method: 'GET',
      url: `/api/v1/users/${owner.id}/avatar`,
      headers: { authorization: ['Bearer', viewerToken].join(' ') },
    });
    expect(privateRead.statusCode).toBe(404);

    await getTestDb()`INSERT INTO person_shares (person_id, recipient_id, visibility)
      VALUES (${owner.id}, ${viewer.id}, 'title')`;
    const sharedRead = await app.inject({
      method: 'GET',
      url: `/api/v1/users/${owner.id}/avatar`,
      headers: { authorization: ['Bearer', viewerToken].join(' ') },
    });
    expect(sharedRead.statusCode).toBe(200);
    expect(sharedRead.rawPayload.equals(tinyJpeg)).toBe(true);

    const anonymousRead = await app.inject({
      method: 'GET',
      url: `/api/v1/users/${owner.id}/avatar`,
    });
    expect(anonymousRead.statusCode).toBe(401);
  });

  it('keeps the active avatar when a replacement is invalid or too large', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const initialUpload = await uploadAvatar(token, tinyJpeg);
    expect(initialUpload.statusCode).toBe(200);
    const originalUrl = initialUpload.json().data.avatar_url;

    const invalidReplacement = await uploadAvatar(token, Buffer.from('not a jpeg'));
    expect(invalidReplacement.statusCode).toBe(400);

    const malformedReplacement = await uploadAvatar(token, malformedJpegFixture);
    expect(malformedReplacement.statusCode).toBe(400);

    const invalidScanParameters = Buffer.from(tinyJpeg);
    const scanOffset = tinyJpeg.indexOf(Buffer.from([0xff, 0xda]));
    invalidScanParameters[scanOffset + 7] = 1;
    const invalidScan = await uploadAvatar(token, invalidScanParameters);
    expect(invalidScan.statusCode).toBe(400);

    const oversizedReplacement = await uploadAvatar(token, Buffer.alloc(1024 * 1024 + 1, 0x41));
    expect(oversizedReplacement.statusCode).toBe(413);

    const profile = await app.inject({
      method: 'GET',
      url: '/api/v1/users/me',
      headers: { authorization: ['Bearer', token].join(' ') },
    });
    expect(profile.json().data.avatar_url).toBe(originalUrl);

    const stillAvailable = await app.inject({
      method: 'GET',
      url: `/api/v1/users/${user.id}/avatar`,
      headers: { authorization: ['Bearer', token].join(' ') },
    });
    expect(stillAvailable.statusCode).toBe(200);
    expect(stillAvailable.rawPayload.equals(tinyJpeg)).toBe(true);
  });

  it('rejects non-JPEG media and images larger than 512 pixels', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);

    const wrongMime = await uploadAvatar(token, tinyJpeg, 'image/png');
    expect(wrongMime.statusCode).toBe(400);

    const oversizedDimension = Buffer.from(tinyJpeg);
    const frameOffset = oversizedDimension.indexOf(Buffer.from([0xff, 0xc0]));
    expect(frameOffset).toBeGreaterThan(0);
    oversizedDimension.writeUInt16BE(513, frameOffset + 7);
    const wrongDimensions = await uploadAvatar(token, oversizedDimension);
    expect(wrongDimensions.statusCode).toBe(400);

    const unauthenticated = await app.inject({
      method: 'PUT',
      url: '/api/v1/users/me/avatar',
    });
    expect(unauthenticated.statusCode).toBe(401);
  });
});
