import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { rmSync } from 'node:fs';
import FormData from 'form-data';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
import type { FastifyInstance } from 'fastify';

let app: FastifyInstance;
const attachmentsDir = process.env['ATTACHMENTS_DIR']!;

beforeAll(async () => {
  app = await buildApp();
  await app.ready();
});

afterAll(async () => {
  await app.close();
  await closeTestDb();
  rmSync(attachmentsDir, { recursive: true, force: true });
});

beforeEach(async () => {
  await cleanupTestDb();
});

async function createCalendar(token: string, name: string): Promise<string> {
  const res = await app.inject({
    method: 'POST',
    url: '/api/v1/calendars',
    headers: { authorization: `Bearer ${token}` },
    payload: { name },
  });
  return JSON.parse(res.body).data.id;
}

async function createEvent(token: string, calendarId: string): Promise<string> {
  const res = await app.inject({
    method: 'POST',
    url: '/api/v1/events',
    headers: { authorization: `Bearer ${token}` },
    payload: {
      calendar_id: calendarId,
      title: 'Attach test',
      start_at: '2025-06-10T10:00:00Z',
      end_at: '2025-06-10T11:00:00Z',
    },
  });
  return JSON.parse(res.body).data.id;
}

function multipartUpload(opts: {
  token: string;
  eventId: string;
  filename: string;
  mime: string;
  body: Buffer;
}) {
  const form = new FormData();
  form.append('file', opts.body, { filename: opts.filename, contentType: opts.mime });
  return app.inject({
    method: 'POST',
    url: `/api/v1/events/${opts.eventId}/attachments`,
    headers: { authorization: `Bearer ${opts.token}`, ...form.getHeaders() },
    payload: form.getBuffer(),
  });
}

describe('Event Attachments', () => {
  it('uploads, lists, downloads and soft-deletes an attachment', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');
    const eventId = await createEvent(token, calId);

    const fileBody = Buffer.from('hello world\n');
    const upload = await multipartUpload({
      token,
      eventId,
      filename: 'notes.txt',
      mime: 'text/plain',
      body: fileBody,
    });
    expect(upload.statusCode).toBe(201);
    const created = JSON.parse(upload.body).data;
    expect(created.id).toBeDefined();
    expect(created.event_id).toBe(eventId);
    expect(created.original_name).toBe('notes.txt');
    expect(created.mime_type).toBe('text/plain');
    expect(created.size_bytes).toBe(fileBody.length);
    expect(created.checksum_sha256).toMatch(/^[a-f0-9]{64}$/);
    expect(created).not.toHaveProperty('storage_path');
    expect(created).not.toHaveProperty('stored_name');

    const list = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/attachments`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(list.statusCode).toBe(200);
    const items = JSON.parse(list.body).data;
    expect(items).toHaveLength(1);
    expect(items[0].id).toBe(created.id);

    const download = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/attachments/${created.id}/download`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(download.statusCode).toBe(200);
    expect(download.headers['content-type']).toContain('text/plain');
    expect(download.headers['content-disposition']).toContain('filename="notes.txt"');
    expect(download.rawPayload.equals(fileBody)).toBe(true);

    const del = await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${eventId}/attachments/${created.id}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(del.statusCode).toBe(200);

    const listAfter = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/attachments`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(JSON.parse(listAfter.body).data).toHaveLength(0);

    const downloadAfter = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/attachments/${created.id}/download`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(downloadAfter.statusCode).toBe(404);
  });

  it('keeps image and PDF attachments available after an app restart', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Persistent attachments');
    const eventId = await createEvent(token, calId);
    const files = [
      {
        filename: 'photo.png',
        mime: 'image/png',
        body: Buffer.from(
          'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/ptcAAAAASUVORK5CYII=',
          'base64',
        ),
      },
      {
        filename: 'document.pdf',
        mime: 'application/pdf',
        body: Buffer.from('%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF\n'),
      },
    ];
    const uploaded = [];

    for (const file of files) {
      const response = await multipartUpload({ token, eventId, ...file });
      expect(response.statusCode).toBe(201);
      uploaded.push(JSON.parse(response.body).data);
    }

    await app.close();
    app = await buildApp();
    await app.ready();

    const list = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/attachments`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(list.statusCode).toBe(200);
    expect(JSON.parse(list.body).data.map((attachment: { id: string }) => attachment.id))
      .toEqual(uploaded.map((attachment: { id: string }) => attachment.id));

    for (const [index, attachment] of uploaded.entries()) {
      const download = await app.inject({
        method: 'GET',
        url: `/api/v1/events/${eventId}/attachments/${attachment.id}/download`,
        headers: { authorization: `Bearer ${token}` },
      });
      expect(download.statusCode).toBe(200);
      expect(download.rawPayload.equals(files[index]!.body)).toBe(true);
    }
  });

  it('accepts arbitrary non-executable MIME types (zip, csv, octet-stream)', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');
    const eventId = await createEvent(token, calId);

    const cases = [
      { filename: 'data.csv', mime: 'text/csv', body: Buffer.from('a,b\n1,2\n') },
      { filename: 'archive.zip', mime: 'application/zip', body: Buffer.from('PK\u0003\u0004fake') },
      { filename: 'unknown.bin', mime: 'application/octet-stream', body: Buffer.from('blob') },
    ];
    for (const c of cases) {
      const res = await multipartUpload({ token, eventId, ...c });
      expect(res.statusCode).toBe(201);
      const data = JSON.parse(res.body).data;
      expect(data.original_name).toBe(c.filename);
      expect(data.mime_type).toBe(c.mime);
    }
  });

  it('rejects denylisted MIME types with 400', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');
    const eventId = await createEvent(token, calId);

    const res = await multipartUpload({
      token,
      eventId,
      filename: 'malware',
      mime: 'application/x-msdownload',
      body: Buffer.from('MZ'),
    });
    expect(res.statusCode).toBe(400);
    expect(JSON.parse(res.body).error.code).toBe('VALIDATION_ERROR');
  });

  it('rejects denylisted file extensions even when mime is octet-stream', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');
    const eventId = await createEvent(token, calId);

    const res = await multipartUpload({
      token,
      eventId,
      filename: 'evil.exe',
      mime: 'application/octet-stream',
      body: Buffer.from('MZ'),
    });
    expect(res.statusCode).toBe(400);
    const body = JSON.parse(res.body);
    expect(body.error.code).toBe('VALIDATION_ERROR');
    expect(body.error.message).toMatch(/extension/i);
  });

  it('rejects files exceeding the size limit with 413', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');
    const eventId = await createEvent(token, calId);

    const huge = Buffer.alloc(1024 * 32, 0x41); // 32 KiB > 16 KiB limit
    const res = await multipartUpload({
      token,
      eventId,
      filename: 'big.txt',
      mime: 'text/plain',
      body: huge,
    });
    expect(res.statusCode).toBe(413);
  });

  it('forbids access to attachments for non-members', async () => {
    const owner = await createTestUser();
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const calId = await createCalendar(ownerToken, 'Private');
    const eventId = await createEvent(ownerToken, calId);

    const upload = await multipartUpload({
      token: ownerToken,
      eventId,
      filename: 'secret.txt',
      mime: 'text/plain',
      body: Buffer.from('classified'),
    });
    const attachmentId = JSON.parse(upload.body).data.id;

    const intruder = await createTestUser();
    const intruderToken = await loginAndGetToken(app, intruder.username, intruder.password);

    const list = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/attachments`,
      headers: { authorization: `Bearer ${intruderToken}` },
    });
    expect(list.statusCode).toBe(403);

    const download = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/attachments/${attachmentId}/download`,
      headers: { authorization: `Bearer ${intruderToken}` },
    });
    expect(download.statusCode).toBe(403);

    const del = await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${eventId}/attachments/${attachmentId}`,
      headers: { authorization: `Bearer ${intruderToken}` },
    });
    expect(del.statusCode).toBe(403);
  });

  it('returns 404 for an unknown event', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const res = await multipartUpload({
      token,
      eventId: '00000000-0000-0000-0000-000000000000',
      filename: 'a.txt',
      mime: 'text/plain',
      body: Buffer.from('x'),
    });
    expect(res.statusCode).toBe(404);
  });

  it('requires authentication', async () => {
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/events/00000000-0000-0000-0000-000000000000/attachments',
    });
    expect(res.statusCode).toBe(401);
  });

  it('rejects non-multipart upload requests', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');
    const eventId = await createEvent(token, calId);

    const res = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/attachments`,
      headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' },
      payload: { not: 'multipart' },
    });
    expect(res.statusCode).toBe(400);
  });

  it("forbids an accepted non-owner member from deleting another uploader attachment", async () => {
    const owner = await createTestUser();
    const member = await createTestUser();
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const memberToken = await loginAndGetToken(app, member.username, member.password);
    const calId = await createCalendar(ownerToken, "Shared");
    const eventId = await createEvent(ownerToken, calId);

    const invite = await app.inject({
      method: "POST",
      url: `/api/v1/calendars/${calId}/invites`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: { username: member.username },
    });
    const inviteId = JSON.parse(invite.body).data.id;
    await app.inject({
      method: "PATCH",
      url: `/api/v1/calendars/${calId}/invites/${inviteId}`,
      headers: { authorization: ["Bearer", memberToken].join(" ") },
      payload: { action: "accept" },
    });

    const upload = await multipartUpload({
      token: ownerToken,
      eventId,
      filename: "owner.txt",
      mime: "text/plain",
      body: Buffer.from("owner attachment"),
    });
    const attachmentId = JSON.parse(upload.body).data.id;
    const remove = await app.inject({
      method: "DELETE",
      url: `/api/v1/events/${eventId}/attachments/${attachmentId}`,
      headers: { authorization: ["Bearer", memberToken].join(" ") },
    });
    expect(remove.statusCode).toBe(403);
  });

});
