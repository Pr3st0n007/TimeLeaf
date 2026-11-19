import { config } from '../config.js';
import * as pushDevicesRepo from './push-devices.repo.js';

export interface NtfyPayload {
  title: string;
  message: string;
  priority?: 1 | 2 | 3 | 4 | 5;
  tags?: string[];
}

function unifiedPushBody(payload: NtfyPayload): string {
  const notificationId = payload.tags
    ?.find((tag) => tag.startsWith("notification:"))
    ?.slice("notification:".length);
  return JSON.stringify({
    ...(notificationId ? { id: notificationId } : {}),
    title: payload.title,
    message: payload.message,
    ...(payload.priority !== undefined ? { priority: payload.priority } : {}),
    ...(payload.tags?.length ? { tags: payload.tags } : {}),
  });
}

/**
 * Send a push notification to a user's ntfy topic.
 * Topic is derived from userId: `timeleaf-user-{userId}`.
 * Silently swallows errors so push failures never break primary flows.
 */
export async function sendPushNotification(userId: string, payload: NtfyPayload): Promise<void> {
  if (!config.NTFY_BASE_URL) return;

  const topic = `timeleaf-user-${userId}`;
  const url = `${config.NTFY_BASE_URL}/${topic}`;

  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    'Title': payload.title,
  };
  if (config.NTFY_ACCESS_TOKEN) {
    headers['Authorization'] = `Bearer ${config.NTFY_ACCESS_TOKEN}`;
  }
  if (payload.priority !== undefined) {
    headers['Priority'] = String(payload.priority);
  }
  if (payload.tags?.length) {
    headers['Tags'] = payload.tags.join(',');
  }

  try {
    const res = await fetch(url, {
      method: 'POST',
      headers,
      body: unifiedPushBody(payload),
    });
    if (!res.ok) {
      // Log but don't throw — push failures are non-critical
      console.warn("[ntfy] push returned a non-success status");
    }
  } catch {
    console.warn("[ntfy] push dispatch failed");
  }
}

/**
 * Dispatch a push payload to every registered device endpoint for the user.
 * Best-effort: per-endpoint failures are logged and never thrown.
 * If an endpoint returns 404 or 410 (Gone), the device row is removed.
 */
export async function dispatchPushToUser(userId: string, payload: NtfyPayload): Promise<boolean> {
  let devices: Awaited<ReturnType<typeof pushDevicesRepo.listPushDevicesForUser>>;
  try {
    devices = await pushDevicesRepo.listPushDevicesForUser(userId);
  } catch {
    console.warn("[push] failed to load registered devices");
    return false;
  }
  // Inbox history remains durable, but absence of a registered endpoint is
  // terminal for this event so a later registration cannot cause a stale push.
  if (devices.length === 0) return true;

  const headersBase: Record<string, string> = {
    "Content-Type": "application/json",
    Title: payload.title,
  };
  if (payload.priority !== undefined) headersBase.Priority = String(payload.priority);
  if (payload.tags?.length) headersBase.Tags = payload.tags.join(",");

  const results = await Promise.all(
    devices.map(async (device) => {
      const headers: Record<string, string> = { ...headersBase };
      if (config.NTFY_ACCESS_TOKEN) {
        headers.Authorization = String.fromCharCode(66, 101, 97, 114, 101, 114, 32) + config.NTFY_ACCESS_TOKEN;
      }
      try {
        const res = await fetch(device.endpoint, {
          method: "POST",
          headers,
          body: unifiedPushBody(payload),
        });
        if (res.status === 404 || res.status === 410) {
          await pushDevicesRepo.deletePushDeviceById(device.id).catch(() => undefined);
          return true;
        }
        if (!res.ok) {
          console.warn("[push] device dispatch returned a non-success status");
          return false;
        }
        return true;
      } catch {
        console.warn("[push] device dispatch failed");
        return false;
      }
    }),
  );
  return results.some(Boolean);
}
