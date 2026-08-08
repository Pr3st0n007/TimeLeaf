import { createHash, randomUUID } from 'node:crypto';
import { mkdir, unlink, stat, writeFile } from 'node:fs/promises';
import { createReadStream } from 'node:fs';
import path from 'node:path';
import type { Readable } from 'node:stream';

import { AppError, ErrorCodes } from '@timeleaf/shared';
import { config } from '../config.js';
import { findEventById } from '../events/events.repo.js';
import { findMemberByCalendarAndUser } from '../calendars/calendars.repo.js';
import * as repo from './attachments.repo.js';
import type { DbEventAttachment } from './attachments.repo.js';

export const MAX_ORIGINAL_NAME_LENGTH = 255;

function parseList(raw: string): string[] {
  return raw
    .split(',')
    .map((s) => s.trim().toLowerCase())
    .filter((s) => s.length > 0);
}

function getAllowedMimeSet(): Set<string> {
  return new Set(parseList(config.ATTACHMENTS_ALLOWED_MIME));
}

function getBlockedMimeSet(): Set<string> {
  return new Set(parseList(config.ATTACHMENTS_BLOCKED_MIME));
}

function getBlockedExtensionSet(): Set<string> {
  return new Set(
    parseList(config.ATTACHMENTS_BLOCKED_EXTENSIONS).map((e) =>
      e.startsWith('.') ? e : `.${e}`,
    ),
  );
}

/**
 * Return true when an attachment with the given original filename should be
 * served as `application/octet-stream` regardless of its stored MIME type.
 * Used as defence in depth against XSS / drive-by execution: a denylisted
 * extension always downloads as a binary blob even if the upload bypassed the
 * MIME check (e.g. via an `application/octet-stream` upload).
 */
export function shouldForceBinaryDownload(originalName: string): boolean {
  const ext = path.extname(originalName).toLowerCase();
  if (!ext) return false;
  return getBlockedExtensionSet().has(ext);
}

/**
 * Sanitize a user-provided filename so it can be safely stored as metadata
 * and surfaced in a Content-Disposition header.
 *
 *  - Strips any directory component (defends against path traversal in the
 *    original_name field even though stored_name is what hits the filesystem)
 *  - Removes control characters and quotes
 *  - Collapses whitespace
 *  - Truncates to a safe length
 */
export function sanitizeOriginalName(rawName: string | undefined | null): string {
  const fallback = 'file';
  if (!rawName) return fallback;
  const base = path.basename(rawName.replace(/\\/g, '/'));
  // eslint-disable-next-line no-control-regex
  const cleaned = base.replace(/[\u0000-\u001F\u007F"<>:|?*]+/g, '_').replace(/\s+/g, ' ').trim();
  if (!cleaned || cleaned === '.' || cleaned === '..') return fallback;
  return cleaned.length > MAX_ORIGINAL_NAME_LENGTH
    ? cleaned.slice(0, MAX_ORIGINAL_NAME_LENGTH)
    : cleaned;
}

function buildStoredName(originalName: string): string {
  const ext = path.extname(originalName).toLowerCase();
  // Keep only safe extension characters; otherwise drop it entirely.
  const safeExt = /^\.[A-Za-z0-9]{1,16}$/.test(ext) ? ext : '';
  return `${randomUUID()}${safeExt}`;
}

/**
 * Build the relative storage key (event-bucketed) that is persisted in the DB.
 * The absolute on-disk path is derived at runtime from `config.ATTACHMENTS_DIR`
 * via `resolveStoragePath`, so the storage root can be changed between
 * deployments without invalidating existing rows.
 */
function buildStorageKey(eventId: string, storedName: string): string {
  return path.posix.join(eventId, storedName);
}

function resolveStoragePath(storageKey: string): string {
  // Defence in depth: ensure the storage_path stored in the DB cannot escape
  // the configured root, e.g. via a tampered `../` prefix.
  const root = path.resolve(config.ATTACHMENTS_DIR);
  const resolved = path.resolve(root, storageKey);
  if (resolved !== root && !resolved.startsWith(root + path.sep)) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Attachment not found', 404);
  }
  return resolved;
}

async function assertCalendarMember(eventId: string, userId: string) {
  const event = await findEventById(eventId);
  if (!event) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  }
  const member = await findMemberByCalendarAndUser(event.calendar_id, userId);
  if (!member || !member.accepted_at) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  }
  return event;
}

export interface UploadInput {
  eventId: string;
  userId: string;
  originalName: string;
  mimeType: string;
  data: Readable;
}

export async function uploadAttachment(input: UploadInput): Promise<DbEventAttachment> {
  await assertCalendarMember(input.eventId, input.userId);

  const mime = input.mimeType?.toLowerCase().trim() || 'application/octet-stream';
  const originalName = sanitizeOriginalName(input.originalName);
  const ext = path.extname(originalName).toLowerCase();

  // Filename extension denylist runs first because browsers frequently report
  // `application/octet-stream` for unknown types, which would otherwise slip
  // past a pure MIME check.
  if (ext && getBlockedExtensionSet().has(ext)) {
    throw new AppError(
      ErrorCodes.VALIDATION_ERROR,
      `File extension not allowed: ${ext}`,
      400,
    );
  }

  // Two policy modes:
  //   * If `ATTACHMENTS_ALLOWED_MIME` is non-empty, behave as a strict
  //     allowlist (legacy behaviour, useful for tightly locked-down deployments).
  //   * Otherwise, accept any MIME except those explicitly denied via
  //     `ATTACHMENTS_BLOCKED_MIME` (default: common executables/scripts).
  const allowed = getAllowedMimeSet();
  if (allowed.size > 0) {
    if (!allowed.has(mime)) {
      throw new AppError(
        ErrorCodes.VALIDATION_ERROR,
        `MIME type not allowed: ${mime}`,
        400,
      );
    }
  } else if (getBlockedMimeSet().has(mime)) {
    throw new AppError(
      ErrorCodes.VALIDATION_ERROR,
      `MIME type not allowed: ${mime}`,
      400,
    );
  }

  const storedName = buildStoredName(originalName);
  const storageKey = buildStorageKey(input.eventId, storedName);
  const absolutePath = resolveStoragePath(storageKey);

  await mkdir(path.dirname(absolutePath), { recursive: true });

  // Stream the upload into memory while enforcing the size limit. We accumulate
  // chunks to compute a SHA-256 and so we only persist a fully-validated buffer
  // (no half-written files on the disk if the request aborts mid-stream).
  const max = config.ATTACHMENTS_MAX_FILE_SIZE;
  const chunks: Buffer[] = [];
  const hash = createHash('sha256');
  let total = 0;
  let truncated = false;

  for await (const chunk of input.data as AsyncIterable<Buffer>) {
    total += chunk.length;
    if (total > max) {
      truncated = true;
      break;
    }
    hash.update(chunk);
    chunks.push(chunk);
  }

  // @fastify/multipart sets a `truncated` property on the file stream when the
  // configured limit is reached; we also track our own counter as a defence in
  // depth in case the property is unavailable.
  const streamTruncated =
    (input.data as { truncated?: boolean }).truncated === true || truncated;
  if (streamTruncated) {
    throw new AppError(
      ErrorCodes.VALIDATION_ERROR,
      `File exceeds the maximum allowed size of ${max} bytes`,
      413,
    );
  }

  if (total === 0) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Uploaded file is empty', 400);
  }

  const buffer = Buffer.concat(chunks, total);
  const checksum = hash.digest('hex');

  await writeFile(absolutePath, buffer, { mode: 0o640 });

  try {
    return await repo.insertAttachment({
      event_id: input.eventId,
      uploaded_by: input.userId,
      original_name: originalName,
      stored_name: storedName,
      mime_type: mime,
      size_bytes: total,
      storage_path: storageKey,
      checksum_sha256: checksum,
    });
  } catch (err) {
    // Roll back the on-disk file if the DB insert fails so we don't accumulate
    // orphaned files.
    await unlink(absolutePath).catch(() => undefined);
    throw err;
  }
}

export async function listAttachments(
  eventId: string,
  userId: string,
): Promise<DbEventAttachment[]> {
  await assertCalendarMember(eventId, userId);
  return repo.listAttachmentsByEvent(eventId);
}

export interface AttachmentDownload {
  attachment: DbEventAttachment;
  stream: NodeJS.ReadableStream;
  size: number;
}

export async function getAttachmentForDownload(
  eventId: string,
  attachmentId: string,
  userId: string,
): Promise<AttachmentDownload> {
  await assertCalendarMember(eventId, userId);
  const attachment = await repo.findAttachmentById(attachmentId);
  if (!attachment || attachment.event_id !== eventId) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Attachment not found', 404);
  }

  // Defence-in-depth: storage_path is stored as a relative key. Resolve it
  // against the *current* config and verify the resulting absolute path lives
  // inside the configured root before opening the file.
  let resolvedFile: string;
  try {
    resolvedFile = resolveStoragePath(attachment.storage_path);
  } catch {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Attachment not found', 404);
  }

  let size: number;
  try {
    const s = await stat(resolvedFile);
    size = s.size;
  } catch {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Attachment file missing', 404);
  }

  return {
    attachment,
    stream: createReadStream(resolvedFile),
    size,
  };
}

export async function deleteAttachment(
  eventId: string,
  attachmentId: string,
  userId: string,
): Promise<void> {
  const event = await assertCalendarMember(eventId, userId);
  const attachment = await repo.findAttachmentById(attachmentId);
  if (!attachment || attachment.event_id !== eventId) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Attachment not found', 404);
  }
  const member = await findMemberByCalendarAndUser(event.calendar_id, userId);
  const isAcceptedOwner = member?.accepted_at !== null && member?.accepted_at !== undefined && member.role === 'owner';
  if (attachment.uploaded_by !== userId && !isAcceptedOwner) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Only the uploader or a calendar owner can delete this attachment', 403);
  }
  await repo.softDeleteAttachment(attachmentId);
  // Physical file is intentionally left in place; an out-of-band cleanup job
  // can purge files for soft-deleted attachments later.
}
