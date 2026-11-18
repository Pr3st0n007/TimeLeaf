import { AppError, ErrorCodes, toCanonicalGermanStatesPatch } from '@timeleaf/shared';
import type { DateFormat, GermanState, Language, TimeFormat, WeekStart } from '@timeleaf/shared';
import { randomUUID } from 'node:crypto';
import type { Readable } from 'node:stream';
import * as repo from './users.repo.js';
import { listPeople } from '../people/people.repo.js';
import { listCalendarsForUser } from '../calendars/calendars.repo.js';
import sharp from 'sharp';

export const MAX_AVATAR_BYTES = 1024 * 1024;
const MAX_AVATAR_DIMENSION = 512;
const JPEG_START = Buffer.from([0xff, 0xd8]);
const JPEG_END = Buffer.from([0xff, 0xd9]);
const JPEG_START_OF_FRAME = new Set([0xc0, 0xc1, 0xc2, 0xc3, 0xc5, 0xc6, 0xc7, 0xc9, 0xca, 0xcb, 0xcd, 0xce, 0xcf]);

async function isValidAvatarJpeg(data: Buffer): Promise<boolean> {
  if (
    data.length < 4 ||
    !data.subarray(0, JPEG_START.length).equals(JPEG_START) ||
    !data.subarray(-JPEG_END.length).equals(JPEG_END)
  ) {
    return false;
  }

  let width = 0;
  let height = 0;
  let hasScan = false;
  let offset = JPEG_START.length;

  while (offset < data.length - JPEG_END.length) {
    if (data[offset] !== 0xff) return false;
    while (data[offset] === 0xff) offset += 1;
    const marker = data[offset];
    offset += 1;
    if (marker === undefined || marker === 0xd9) return false;
    if (marker === 0xd8 || marker === 0x01 || (marker >= 0xd0 && marker <= 0xd7)) continue;
    if (offset + 2 > data.length) return false;

    const segmentLength = data.readUInt16BE(offset);
    if (segmentLength < 2 || offset + segmentLength > data.length) return false;

    if (JPEG_START_OF_FRAME.has(marker)) {
      if (segmentLength < 8) return false;
      height = data.readUInt16BE(offset + 3);
      width = data.readUInt16BE(offset + 5);
      if (
        width === 0 ||
        height === 0 ||
        Math.max(width, height) > MAX_AVATAR_DIMENSION
      ) {
        return false;
      }
    }

    offset += segmentLength;
    if (marker === 0xda) {
      hasScan = true;
      break;
    }
  }

  if (!hasScan || width === 0 || height === 0) return false;

  try {
    await sharp(data, {
      failOn: 'warning',
      limitInputPixels: MAX_AVATAR_DIMENSION ** 2,
    }).raw().toBuffer();
    return true;
  } catch {
    return false;
  }
}

async function readAvatar(data: Readable): Promise<Buffer> {
  const chunks: Buffer[] = [];
  let total = 0;
  let exceedsLimit = false;

  for await (const chunk of data as AsyncIterable<Buffer>) {
    const bytes = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
    total += bytes.length;
    if (total > MAX_AVATAR_BYTES) {
      exceedsLimit = true;
      continue;
    }
    chunks.push(bytes);
  }

  if ((data as { truncated?: boolean }).truncated || exceedsLimit) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Avatar exceeds the maximum allowed size', 413);
  }
  if (total === 0) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Avatar image is empty', 400);
  }

  const image = Buffer.concat(chunks, total);
  if (!(await isValidAvatarJpeg(image))) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Avatar must be a JPEG no larger than 512 pixels', 400);
  }
  return image;
}

export async function getMe(userId: string) {
  const user = await repo.findUserById(userId);
  if (!user) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'User not found', 404);
  return user;
}

export async function updateMe(
  userId: string,
  params: {
    display_name?: string;
    timezone?: string;
    use_browser_timezone?: boolean;
    language?: Language;
    date_format?: DateFormat;
    time_format?: TimeFormat;
    week_start?: WeekStart;
    german_states?: GermanState[];
    german_state?: GermanState | null;
    public_holidays_enabled?: boolean;
    default_event_calendar_id?: string;
    default_task_calendar_id?: string;
    default_memo_calendar_id?: string;
  },
) {
  // Canonical german_states wins over legacy german_state (see toCanonicalGermanStatesPatch).
  const statesPatch = toCanonicalGermanStatesPatch(params);
  const defaults = [
    params.default_event_calendar_id,
    params.default_task_calendar_id,
    params.default_memo_calendar_id,
  ].filter((calendarId): calendarId is string => Boolean(calendarId));
  if (defaults.length > 0) {
    const accessibleIds = new Set((await listCalendarsForUser(userId)).map((calendar) => calendar.id));
    if (defaults.some((calendarId) => !accessibleIds.has(calendarId))) {
      throw new AppError(ErrorCodes.FORBIDDEN, 'Default calendars must be calendars you can access', 403);
    }
  }
  const { german_state: _legacy, german_states: _states, ...repoParams } = params;
  const updated = await repo.updateUser(userId, { ...repoParams, ...statesPatch });
  if (!updated) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'User not found', 404);
  return updated;
}

export async function uploadAvatar(userId: string, mimeType: string, data: Readable): Promise<string> {
  if (mimeType.toLowerCase().trim() !== 'image/jpeg') {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Avatar must be a JPEG image', 400);
  }

  const image = await readAvatar(data);
  const avatarUrl = `/api/v1/users/${userId}/avatar?v=${randomUUID()}`;
  const updated = await repo.updateUserAvatar(userId, image, avatarUrl);
  if (!updated) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'User not found', 404);
  return avatarUrl;
}

export async function getAvatar(actorUserId: string, targetUserId: string): Promise<Buffer> {
  if (actorUserId !== targetUserId) {
    const visiblePeople = await listPeople(actorUserId);
    if (!visiblePeople.some((person) => person.user_id === targetUserId)) {
      throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Avatar not found', 404);
    }
  }

  const avatar = await repo.findUserAvatar(targetUserId);
  if (!avatar) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Avatar not found', 404);
  return avatar;
}

export async function searchUsers(userId: string, query: string) {
  if (!query || query.trim().length < 2) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Query must be at least 2 characters', 422);
  }
  const visibleIds = (await listPeople(userId)).map((person) => person.id);
  const users = await repo.searchUsers(query.trim(), visibleIds, 10);
  return users.map((user) => ({ id: user.id, username: user.username, display_name: user.display_name,
    email: user.id === userId ? user.email : null, avatar_url: user.avatar_url }));
}
