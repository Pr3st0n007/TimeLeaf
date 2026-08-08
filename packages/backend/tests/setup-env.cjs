/**
 * Runs before any test module is loaded. Used to seed environment defaults
 * that must be present before `config.ts` evaluates (it parses `process.env`
 * eagerly at import time).
 */
const { mkdtempSync } = require('node:fs');
const { tmpdir } = require('node:os');
const path = require('node:path');
const { generateKeyPairSync } = require('node:crypto');

const { privateKey, publicKey } = generateKeyPairSync('rsa', {
  modulusLength: 2048,
  publicKeyEncoding: { type: 'spki', format: 'pem' },
  privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
});

process.env.NODE_ENV = 'test';
process.env.JWT_PRIVATE_KEY = privateKey;
process.env.JWT_PUBLIC_KEY = publicKey;

if (!process.env.ATTACHMENTS_DIR) {
  process.env.ATTACHMENTS_DIR = mkdtempSync(path.join(tmpdir(), 'tl-attachments-'));
}
if (!process.env.ATTACHMENTS_MAX_FILE_SIZE) {
  // 16 KiB is small enough to exercise the size-limit path quickly.
  process.env.ATTACHMENTS_MAX_FILE_SIZE = String(16 * 1024);
}
// Intentionally do NOT set ATTACHMENTS_ALLOWED_MIME so tests exercise the
// default denylist mode (any MIME except executables/scripts).
