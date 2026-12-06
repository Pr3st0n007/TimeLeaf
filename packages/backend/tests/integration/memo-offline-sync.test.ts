import { afterAll, beforeAll, beforeEach, describe, expect, it } from '@jest/globals';
import fs from 'node:fs';
import path from 'node:path';
import type { FastifyInstance } from 'fastify';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';

let app: FastifyInstance;

beforeAll(async () => {
  app = await buildApp();
  await app.ready();
});

afterAll(async () => {
  await app.close();
  await closeTestDb();
});

beforeEach(cleanupTestDb);

type Actor = { id: string; username: string; token: string };

async function actor(): Promise<Actor> {
  const user = await createTestUser();
  return { ...user, token: await loginAndGetToken(app, user.username, user.password) };
}

function call(token: string, method: 'GET' | 'POST' | 'PATCH' | 'DELETE', url: string, payload?: unknown) {
  return app.inject({ method, url: `/api/v1${url}`, headers: { authorization: `Bearer ${token}` }, payload });
}

async function createCalendar(owner: Actor): Promise<string> {
  return (await call(owner.token, 'POST', '/calendars', { name: 'Family' })).json().data.id;
}

async function addMember(owner: Actor, calendarId: string, member: Actor) {
  const invite = (await call(owner.token, 'POST', `/calendars/${calendarId}/invites`, {
    username: member.username,
  })).json().data;
  await call(member.token, 'PATCH', `/calendars/${calendarId}/invites/${invite.id}`, { action: 'accept' });
}

async function createMemo(token: string, calendarId: string, body = 'Original') {
  const res = await call(token, 'POST', `/calendars/${calendarId}/memos`, { body });
  expect(res.statusCode).toBe(201);
  return res.json().data as { id: string; body: string; version: number };
}

async function memoRow(id: string) {
  const [row] = await getTestDb()<{ body: string; version: number; deleted_at: Date | null }[]>`
    SELECT body, version, deleted_at FROM memos WHERE id = ${id}
  `;
  return row;
}

describe('memo versioning and optimistic locking (#265)', () => {
  it('exposes version 1 on create and in the list, and bumps it on a text change', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const memo = await createMemo(owner.token, calendarId);
    expect(memo.version).toBe(1);

    const list = await call(owner.token, 'GET', `/calendars/${calendarId}/memos`);
    expect(list.json().data[0].version).toBe(1);

    const patch = await call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Edited', version: 1 });
    expect(patch.statusCode).toBe(200);
    expect(patch.json().data).toMatchObject({ body: 'Edited', version: 2 });
  });

  it('rejects a stale edit with different text as a 409 body conflict and keeps the server text', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const memo = await createMemo(owner.token, calendarId);
    await call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Server text', version: 1 });

    const stale = await call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Offline text', version: 1 });
    expect(stale.statusCode).toBe(409);
    const error = stale.json().error;
    expect(error.code).toBe('CONFLICT');
    expect(error.details).toMatchObject({
      reason: 'field_conflict',
      conflicting_fields: ['body'],
      your_changes: { body: 'Offline text', version: 1 },
      current_server_state: { id: memo.id, body: 'Server text', version: 2, deleted: false },
    });
    expect(await memoRow(memo.id)).toMatchObject({ body: 'Server text', version: 2 });
  });

  it('treats a stale edit with identical resulting text as success without bumping the version', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const memo = await createMemo(owner.token, calendarId);
    await call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Same', version: 1 });

    const replay = await call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Same', version: 1 });
    expect(replay.statusCode).toBe(200);
    expect(replay.json().data).toMatchObject({ body: 'Same', version: 2 });

    const unchanged = await call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Same', version: 2 });
    expect(unchanged.statusCode).toBe(200);
    expect(unchanged.json().data.version).toBe(2);
  });

  it('atomically accepts exactly one of two concurrent different edits on the same version', async () => {
    const owner = await actor();
    const member = await actor();
    const calendarId = await createCalendar(owner);
    await addMember(owner, calendarId, member);
    const memo = await createMemo(member.token, calendarId);

    const results = await Promise.all([
      call(member.token, 'PATCH', `/memos/${memo.id}`, { body: 'Member edit', version: 1 }),
      call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Owner edit', version: 1 }),
    ]);
    expect(results.map((r) => r.statusCode).sort()).toEqual([200, 409]);
    const winner = results.find((r) => r.statusCode === 200)!.json().data.body;
    expect(await memoRow(memo.id)).toMatchObject({ body: winner, version: 2 });
  });

  it('reports a versioned edit of a deleted memo as target_deleted, keeping 404 for legacy edits', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const memo = await createMemo(owner.token, calendarId);
    expect((await call(owner.token, 'DELETE', `/memos/${memo.id}?version=1`)).statusCode).toBe(204);

    const versioned = await call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Offline', version: 1 });
    expect(versioned.statusCode).toBe(409);
    expect(versioned.json().error.details).toMatchObject({
      reason: 'target_deleted',
      current_server_state: { id: memo.id, deleted: true, version: 2 },
    });
    const legacy = await call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Offline' });
    expect(legacy.statusCode).toBe(404);
  });

  it('rejects a stale versioned delete after a text change and keeps the memo', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const memo = await createMemo(owner.token, calendarId);
    await call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Changed remotely', version: 1 });

    const stale = await call(owner.token, 'DELETE', `/memos/${memo.id}?version=1`);
    expect(stale.statusCode).toBe(409);
    expect(stale.json().error.details).toMatchObject({
      reason: 'field_conflict',
      conflicting_fields: ['body'],
      your_changes: { delete: true, version: 1 },
      current_server_state: { body: 'Changed remotely', version: 2 },
    });
    expect((await memoRow(memo.id)).deleted_at).toBeNull();
  });

  it('acknowledges repeated and concurrent deletes idempotently (deleted/deleted is not a conflict)', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const memo = await createMemo(owner.token, calendarId);

    const concurrent = await Promise.all([
      call(owner.token, 'DELETE', `/memos/${memo.id}?version=1`),
      call(owner.token, 'DELETE', `/memos/${memo.id}?version=1`),
    ]);
    expect(concurrent.map((r) => r.statusCode)).toEqual([204, 204]);
    expect((await call(owner.token, 'DELETE', `/memos/${memo.id}?version=1`)).statusCode).toBe(204);
    expect((await call(owner.token, 'DELETE', `/memos/${memo.id}`)).statusCode).toBe(204);
    expect(await memoRow(memo.id)).toMatchObject({ version: 2 });
  });

  it('does not acknowledge deletes of a deleted memo to users who could not have deleted it', async () => {
    const owner = await actor();
    const member = await actor();
    const outsider = await actor();
    const calendarId = await createCalendar(owner);
    await addMember(owner, calendarId, member);
    const memo = await createMemo(owner.token, calendarId);
    await call(owner.token, 'DELETE', `/memos/${memo.id}`);

    expect((await call(member.token, 'DELETE', `/memos/${memo.id}`)).statusCode).toBe(404);
    expect((await call(outsider.token, 'DELETE', `/memos/${memo.id}`)).statusCode).toBe(404);
  });

  it('validates the delete version query', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const memo = await createMemo(owner.token, calendarId);
    expect((await call(owner.token, 'DELETE', `/memos/${memo.id}?version=0`)).statusCode).toBe(400);
    expect((await call(owner.token, 'DELETE', `/memos/${memo.id}?version=abc`)).statusCode).toBe(400);
  });

  it('replays an offline memo create by client_request_id without duplicates', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const clientRequestId = crypto.randomUUID();
    const payload = { body: 'Offline memo', client_request_id: clientRequestId };

    const results = await Promise.all([
      call(owner.token, 'POST', `/calendars/${calendarId}/memos`, payload),
      call(owner.token, 'POST', `/calendars/${calendarId}/memos`, payload),
    ]);
    expect(results.map((r) => r.statusCode)).toEqual([201, 201]);
    expect(results[0].json().data.id).toBe(results[1].json().data.id);
    const [{ count }] = await getTestDb()<{ count: number }[]>`
      SELECT COUNT(*)::int AS count FROM memos WHERE calendar_id = ${calendarId}
    `;
    expect(count).toBe(1);

    await call(owner.token, 'DELETE', `/memos/${results[0].json().data.id}`);
    const afterDelete = await call(owner.token, 'POST', `/calendars/${calendarId}/memos`, payload);
    expect(afterDelete.statusCode).toBe(409);
    expect(afterDelete.json().error.details).toMatchObject({
      reason: 'target_deleted',
      current_server_state: { deleted: true },
    });
  });

  it('keeps the memo version independent of comments and reactions', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const memo = await createMemo(owner.token, calendarId);
    await call(owner.token, 'POST', `/memos/${memo.id}/comments`, { body: 'Comment' });
    await call(owner.token, 'POST', `/memos/${memo.id}/reactions`, { emoji: '👍' });

    expect((await memoRow(memo.id)).version).toBe(1);
    const patch = await call(owner.token, 'PATCH', `/memos/${memo.id}`, { body: 'Edited', version: 1 });
    expect(patch.statusCode).toBe(200);
  });

  it('migration gives existing memos a valid initial version', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const sql = getTestDb();
    await sql`DROP INDEX IF EXISTS uq_memos_author_client_request`;
    await sql`ALTER TABLE memos DROP COLUMN IF EXISTS client_request_id`;
    await sql`ALTER TABLE memos DROP COLUMN IF EXISTS version`;
    const [legacy] = await sql<{ id: string }[]>`
      INSERT INTO memos (calendar_id, author_id, body) VALUES (${calendarId}, ${owner.id}, 'Legacy')
      RETURNING id
    `;

    const migration = fs.readFileSync(
      path.resolve(process.cwd(), 'src/db/migrations/20261206_00_issue_265_memo_versioning.sql'),
      'utf8',
    ).split('-- down:')[0];
    await sql.unsafe(migration);
    await sql.unsafe(migration);

    expect((await memoRow(legacy.id)).version).toBe(1);
    await expect(sql`UPDATE memos SET version = 0 WHERE id = ${legacy.id}`).rejects.toThrow();
  });
});

describe('idempotent offline comment and reaction replays (#265)', () => {
  it('memo comments: replayed create is stored once and repeated delete succeeds', async () => {
    const owner = await actor();
    const member = await actor();
    const calendarId = await createCalendar(owner);
    await addMember(owner, calendarId, member);
    const memo = await createMemo(member.token, calendarId);
    const payload = { body: 'Offline comment', client_request_id: crypto.randomUUID() };

    const created = await Promise.all([
      call(member.token, 'POST', `/memos/${memo.id}/comments`, payload),
      call(member.token, 'POST', `/memos/${memo.id}/comments`, payload),
    ]);
    expect(created.map((r) => r.statusCode)).toEqual([201, 201]);
    const commentId = created[0].json().data.id;
    expect(created[1].json().data.id).toBe(commentId);
    expect((await call(member.token, 'GET', `/memos/${memo.id}/comments`)).json().data.items).toHaveLength(1);

    expect((await call(member.token, 'DELETE', `/memos/${memo.id}/comments/${commentId}`)).statusCode).toBe(204);
    expect((await call(member.token, 'DELETE', `/memos/${memo.id}/comments/${commentId}`)).statusCode).toBe(204);
    expect((await call(owner.token, 'DELETE', `/memos/${memo.id}/comments/${commentId}`)).statusCode).toBe(204);
  });

  it('memo comments: a repeated delete is not acknowledged to users who could not delete it', async () => {
    const owner = await actor();
    const author = await actor();
    const other = await actor();
    const calendarId = await createCalendar(owner);
    await addMember(owner, calendarId, author);
    await addMember(owner, calendarId, other);
    const memo = await createMemo(owner.token, calendarId);
    const comment = (await call(author.token, 'POST', `/memos/${memo.id}/comments`, { body: 'Mine' })).json().data;

    expect((await call(other.token, 'DELETE', `/memos/${memo.id}/comments/${comment.id}`)).statusCode).toBe(403);
    await call(author.token, 'DELETE', `/memos/${memo.id}/comments/${comment.id}`);
    expect((await call(other.token, 'DELETE', `/memos/${memo.id}/comments/${comment.id}`)).statusCode).toBe(404);
  });

  it('memo reactions: repeated add counts once and repeated remove succeeds', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const memo = await createMemo(owner.token, calendarId);
    const emoji = encodeURIComponent('🎉');

    const added = await Promise.all([
      call(owner.token, 'POST', `/memos/${memo.id}/reactions`, { emoji: '🎉' }),
      call(owner.token, 'POST', `/memos/${memo.id}/reactions`, { emoji: '🎉' }),
    ]);
    expect(added.map((r) => r.statusCode)).toEqual([200, 200]);
    expect((await call(owner.token, 'GET', `/memos/${memo.id}/reactions`)).json().data)
      .toEqual([expect.objectContaining({ emoji: '🎉', count: 1, reactedByMe: true })]);

    expect((await call(owner.token, 'DELETE', `/memos/${memo.id}/reactions/${emoji}`)).statusCode).toBe(200);
    const again = await call(owner.token, 'DELETE', `/memos/${memo.id}/reactions/${emoji}`);
    expect(again.statusCode).toBe(200);
    expect(again.json().data).toEqual([]);
  });

  it('event comments and reactions: replays are idempotent', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const event = (await call(owner.token, 'POST', '/events', {
      calendar_id: calendarId,
      title: 'Offline event',
      start_at: '2026-12-10T10:00:00Z',
      end_at: '2026-12-10T11:00:00Z',
    })).json().data;
    const payload = { body: 'Offline', client_request_id: crypto.randomUUID() };
    const first = await call(owner.token, 'POST', `/events/${event.id}/comments`, payload);
    const replay = await call(owner.token, 'POST', `/events/${event.id}/comments`, payload);
    expect(replay.json().data.id).toBe(first.json().data.id);

    const commentId = first.json().data.id;
    expect((await call(owner.token, 'DELETE', `/events/${event.id}/comments/${commentId}`)).statusCode).toBe(200);
    expect((await call(owner.token, 'DELETE', `/events/${event.id}/comments/${commentId}`)).statusCode).toBe(200);

    await call(owner.token, 'POST', `/events/${event.id}/reactions`, { emoji: '👍' });
    const reactions = await call(owner.token, 'POST', `/events/${event.id}/reactions`, { emoji: '👍' });
    expect(reactions.json().data).toEqual([expect.objectContaining({ emoji: '👍', count: 1 })]);
    const emoji = encodeURIComponent('👍');
    await call(owner.token, 'DELETE', `/events/${event.id}/reactions/${emoji}`);
    const removedAgain = await call(owner.token, 'DELETE', `/events/${event.id}/reactions/${emoji}`);
    expect(removedAgain.statusCode).toBe(200);
    expect(removedAgain.json().data).toEqual([]);
  });

  it('task comments: replayed create is stored once and repeated delete succeeds', async () => {
    const owner = await actor();
    const calendarId = await createCalendar(owner);
    const task = await call(owner.token, 'POST', '/tasks', { calendar_id: calendarId, title: 'Offline task' });
    expect(task.statusCode).toBe(201);
    const taskId = task.json().data.id;
    const payload = { body: 'Offline task comment', client_request_id: crypto.randomUUID() };

    const created = await Promise.all([
      call(owner.token, 'POST', `/tasks/${taskId}/comments`, payload),
      call(owner.token, 'POST', `/tasks/${taskId}/comments`, payload),
    ]);
    expect(created.map((r) => r.statusCode)).toEqual([201, 201]);
    const commentId = created[0].json().data.id;
    expect(created[1].json().data.id).toBe(commentId);
    expect((await call(owner.token, 'GET', `/tasks/${taskId}/comments`)).json().data.total).toBe(1);

    expect((await call(owner.token, 'DELETE', `/tasks/${taskId}/comments/${commentId}`)).statusCode).toBe(200);
    expect((await call(owner.token, 'DELETE', `/tasks/${taskId}/comments/${commentId}`)).statusCode).toBe(200);
  });
});
