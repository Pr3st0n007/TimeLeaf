import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb } from '../helpers/db.js';
import { createAndLoginTestUser } from '../helpers/auth.js';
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

async function setup(email: string) {
  const { accessToken } = await createAndLoginTestUser(app, { email, display_name: email });
  const headers = { authorization: ['Bearer', accessToken].join(' ') };
  const patch = async (payload: Record<string, unknown>) => {
    const res = await app.inject({ method: 'PATCH', url: '/api/v1/users/me', headers, payload });
    return res;
  };
  const me = async () => (await app.inject({ method: 'GET', url: '/api/v1/users/me', headers })).json().data;
  return { patch, me };
}

describe('German holiday states API (canonical german_states + legacy german_state)', () => {
  it('defaults public_holidays_enabled to true and german_states to an empty list', async () => {
    const { me } = await setup('defaults@example.com');
    const profile = await me();
    expect(profile).toMatchObject({ german_states: [], german_state: null, public_holidays_enabled: true });
  });

  it('round-trips a sorted, deduplicated multi-state selection and mirrors the first code in german_state', async () => {
    const { patch } = await setup('multi@example.com');
    const res = await patch({ german_states: ['NW', 'BE', 'NW'] });
    expect(res.statusCode).toBe(200);
    expect(res.json().data).toMatchObject({ german_states: ['BE', 'NW'], german_state: 'BE' });
  });

  it('rejects unknown state codes in german_states', async () => {
    const { patch, me } = await setup('invalid@example.com');
    const res = await patch({ german_states: ['XX'] });
    expect(res.statusCode).toBeGreaterThanOrEqual(400);
    expect((await me()).german_states).toEqual([]);
  });

  it('treats the legacy singular german_state PATCH as a one-element canonical set', async () => {
    const { patch, me } = await setup('legacy@example.com');
    await patch({ german_states: ['BE', 'HE'] });
    const res = await patch({ german_state: 'BY' });
    expect(res.statusCode).toBe(200);
    expect(await me()).toMatchObject({ german_states: ['BY'], german_state: 'BY' });
  });

  it('clears the selection when the legacy field is sent as empty string or null', async () => {
    const { patch, me } = await setup('clear@example.com');
    await patch({ german_states: ['BE', 'HE'] });
    expect((await patch({ german_state: '' })).json().data).toMatchObject({ german_states: [], german_state: null });
    await patch({ german_states: ['SN'] });
    expect((await patch({ german_state: null })).json().data).toMatchObject({ german_states: [], german_state: null });
    expect(await me()).toMatchObject({ german_states: [], german_state: null });
  });

  it('lets the canonical german_states win when both fields are sent in one PATCH', async () => {
    const { patch } = await setup('precedence@example.com');
    const res = await patch({ german_states: ['HE', 'BE'], german_state: 'BY' });
    expect(res.statusCode).toBe(200);
    expect(res.json().data).toMatchObject({ german_states: ['BE', 'HE'], german_state: 'BE' });
  });

  it('keeps the saved selection when public_holidays_enabled is turned off, and on again', async () => {
    const { patch, me } = await setup('disable@example.com');
    await patch({ german_states: ['BW', 'NI'] });
    const disabled = await patch({ public_holidays_enabled: false });
    expect(disabled.json().data).toMatchObject({ public_holidays_enabled: false, german_states: ['BW', 'NI'] });
    expect(await me()).toMatchObject({ public_holidays_enabled: false, german_states: ['BW', 'NI'] });
    const enabled = await patch({ public_holidays_enabled: true });
    expect(enabled.json().data).toMatchObject({ public_holidays_enabled: true, german_states: ['BW', 'NI'] });
  });

  it('does not change the selection when a PATCH touches neither holiday field', async () => {
    const { patch } = await setup('untouched@example.com');
    await patch({ german_states: ['HH'] });
    const res = await patch({ display_name: 'Renamed' });
    expect(res.json().data).toMatchObject({ german_states: ['HH'], german_state: 'HH' });
  });
});
