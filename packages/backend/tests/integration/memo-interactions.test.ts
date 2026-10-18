import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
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

async function createMemo(token: string): Promise<{ memoId: string; calendarId: string }> {
  const calendarResponse = await app.inject({
    method: 'POST',
    url: '/api/v1/calendars',
    headers: { authorization: 'Bearer ' + token },
    payload: { name: 'Family' },
  });
  const calendarId = JSON.parse(calendarResponse.body).data.id as string;
  const memoResponse = await app.inject({
    method: 'POST',
    url: `/api/v1/calendars/${calendarId}/memos`,
    headers: { authorization: 'Bearer ' + token },
    payload: { body: 'Shared note' },
  });
  return {
    memoId: JSON.parse(memoResponse.body).data.id as string,
    calendarId,
  };
}

describe('Memo comments and reactions', () => {
  it('requires authentication', async () => {
    const response = await app.inject({
      method: 'GET',
      url: '/api/v1/memos/00000000-0000-0000-0000-000000000000/comments',
    });
    expect(response.statusCode).toBe(401);
  });

  it('creates and lists comments and toggles one reaction idempotently', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const { memoId, calendarId } = await createMemo(token);

    const commentResponse = await app.inject({
      method: 'POST',
      url: `/api/v1/memos/${memoId}/comments`,
      headers: { authorization: 'Bearer ' + token },
      payload: { body: 'This is helpful' },
    });
    expect(commentResponse.statusCode).toBe(201);
    expect(JSON.parse(commentResponse.body).data.author_name).toBe(user.display_name);

    const memoListResponse = await app.inject({
      method: 'GET',
      url: `/api/v1/calendars/${calendarId}/memos`,
      headers: { authorization: 'Bearer ' + token },
    });
    expect(JSON.parse(memoListResponse.body).data[0].comments_count).toBe(1);

    const memoUpdate = await app.inject({
      method: 'PATCH',
      url: `/api/v1/memos/${memoId}`,
      headers: { authorization: 'Bearer ' + token },
      payload: { body: 'Updated shared note' },
    });
    expect(memoUpdate.statusCode).toBe(200);
    expect(JSON.parse(memoUpdate.body).data.comments_count).toBe(1);

    const addUrl = `/api/v1/memos/${memoId}/reactions`;
    const add = () => app.inject({
      method: 'POST',
      url: addUrl,
      headers: { authorization: 'Bearer ' + token },
      payload: { emoji: '👍' },
    });
    expect((await add()).statusCode).toBe(200);
    const repeated = await add();
    expect(repeated.statusCode).toBe(200);
    expect(JSON.parse(repeated.body).data).toEqual([
      expect.objectContaining({ emoji: '👍', count: 1, reactedByMe: true }),
    ]);

    const remove = await app.inject({
      method: 'DELETE',
      url: `${addUrl}/%F0%9F%91%8D`,
      headers: { authorization: 'Bearer ' + token },
    });
    expect(remove.statusCode).toBe(200);
    expect(JSON.parse(remove.body).data).toEqual([]);
  });

  it('prevents non-members from reading or reacting to a memo', async () => {
    const owner = await createTestUser({ email: `owner+${Date.now()}@example.com` });
    const outsider = await createTestUser({ email: `outsider+${Date.now()}@example.com` });
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const outsiderToken = await loginAndGetToken(app, outsider.username, outsider.password);
    const { memoId } = await createMemo(ownerToken);

    const comments = await app.inject({
      method: 'GET',
      url: `/api/v1/memos/${memoId}/comments`,
      headers: { authorization: 'Bearer ' + outsiderToken },
    });
    const reactions = await app.inject({
      method: 'POST',
      url: `/api/v1/memos/${memoId}/reactions`,
      headers: { authorization: 'Bearer ' + outsiderToken },
      payload: { emoji: '❤️' },
    });
    expect(comments.statusCode).toBe(403);
    expect(reactions.statusCode).toBe(403);
  });

  it('rejects memo discussion access after the parent calendar is deleted', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const { memoId, calendarId } = await createMemo(token);
    await getTestDb()`UPDATE calendars SET deleted_at = now() WHERE id = ${calendarId}`;

    const comments = await app.inject({
      method: 'GET',
      url: `/api/v1/memos/${memoId}/comments`,
      headers: { authorization: 'Bearer ' + token },
    });
    const reaction = await app.inject({
      method: 'POST',
      url: `/api/v1/memos/${memoId}/reactions`,
      headers: { authorization: 'Bearer ' + token },
      payload: { emoji: '👍' },
    });

    expect(comments.statusCode).toBe(404);
    expect(reaction.statusCode).toBe(404);
  });
});
