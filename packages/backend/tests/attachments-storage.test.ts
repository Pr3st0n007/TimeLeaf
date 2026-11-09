import { afterEach, describe, expect, it } from '@jest/globals';
import { spawnSync } from 'node:child_process';
import { mkdtemp, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import { parse } from 'dotenv';
import os from 'node:os';
import path from 'node:path';
import { ensureAttachmentStorage } from '../src/attachments/storage.js';

let temporaryRoot: string | undefined;

afterEach(async () => {
  if (temporaryRoot) {
    await rm(temporaryRoot, { recursive: true, force: true });
    temporaryRoot = undefined;
  }
});

describe('ensureAttachmentStorage', () => {
  it('configures local development storage under the workspace data directory', async () => {
    const templatePath = path.resolve(process.cwd(), '../../infrastructure/.env.example');
    const template = parse(await readFile(templatePath, 'utf8'));
    const configuredDirectory = path.resolve(process.cwd(), template['ATTACHMENTS_DIR'] ?? '');

    expect(configuredDirectory).toBe(path.resolve(process.cwd(), '../../data/attachments'));
  });

  it('creates a missing directory and verifies it can write files', async () => {
    temporaryRoot = await mkdtemp(path.join(os.tmpdir(), 'timeleaf-storage-'));
    const directory = path.join(temporaryRoot, 'nested', 'attachments');

    await expect(ensureAttachmentStorage(directory)).resolves.toBeUndefined();
    await expect(readdir(directory)).resolves.toEqual([]);
  });

  it('reports an actionable error when the configured path cannot be created', async () => {
    temporaryRoot = await mkdtemp(path.join(os.tmpdir(), 'timeleaf-storage-'));
    const filePath = path.join(temporaryRoot, 'not-a-directory');
    await writeFile(filePath, '');

    await expect(ensureAttachmentStorage(path.join(filePath, 'attachments')))
      .rejects.toThrow(/Attachment storage directory .* must be writable/);
  });

  it('prevents server startup when configured storage is unusable', async () => {
    temporaryRoot = await mkdtemp(path.join(os.tmpdir(), 'timeleaf-storage-'));
    const filePath = path.join(temporaryRoot, 'not-a-directory');
    const directory = path.join(filePath, 'attachments');
    await writeFile(filePath, '');

    const result = spawnSync('pnpm', ['exec', 'tsx', 'src/server.ts'], {
      cwd: process.cwd(),
      env: { ...process.env, ATTACHMENTS_DIR: directory },
      encoding: 'utf8',
    });
    const output = `${result.stdout}${result.stderr}`;

    expect(result.status).toBe(1);
    expect(output).toContain(`Attachment storage directory "${directory}" must be writable`);
    expect(output).not.toContain('connect ECONNREFUSED');
  });
});