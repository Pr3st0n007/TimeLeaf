import { config } from '../config.js';
import * as pushDevicesRepo from './push-devices.repo.js';

export interface NtfyPayload {
  title: string;
  message: string;
  priority?: 1 | 2 | 3 | 4 | 5;
  tags?: string[];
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
      body: payload.message,
    });
    if (!res.ok) {
      // Log but don't throw — push failures are non-critical
      console.warn(`[ntfy] push to topic ${topic} failed: ${res.status}`);
    }
  } catch (err) {
    console.warn('[ntfy] push dispatch error:', err instanceof Error ? err.message : err);
  }
}

/**
 * Dispatch a push payload to every registered device endpoint for the user.
 * Best-effort: per-endpoint failures are logged and never thrown.
 * If an endpoint returns 404 or 410 (Gone), the device row is removed.
 */
export async function dispatchPushToUser(userId: string, payload: NtfyPayload): Promise<void> {
  let devices: Awaited<ReturnType<typeof pushDevicesRepo.listPushDevicesForUser>>;
  try {
    devices = await pushDevicesRepo.listPushDevicesForUser(userId);
  } catch (err) {
    console.warn('[push] failed to load devices:', err instanceof Error ? err.message : err);
    return;
  }
  if (devices.length === 0) return;

  const headersBase: Record<string, string> = {
    'Content-Type': 'application/json',
    'Title': payload.title,
  };
  if (payload.priority !== undefined) headersBase['Priority'] = String(payload.priority);
  if (payload.tags?.length) headersBase['Tags'] = payload.tags.join(',');

  await Promise.all(
    devices.map(async (device) => {
      const headers: Record<string, string> = { ...headersBase };
      // Optional shared bearer for self-hosted ntfy with auth.
      if (config.NTFY_ACCESS_TOKEN) {
        headers['Authorization'] = `Bearer ${config.NTFY_ACCESS_TOKEN}`;
      }
      try {
        const res = await fetch(device.endpoint, {
          method: 'POST',
          headers,
          body: payload.message,
        });
        if (res.status === 404 || res.status === 410) {
          // Endpoint is gone — clean up the device registration.
          await pushDevicesRepo.deletePushDeviceById(device.id).catch((err) => {
            console.warn('[push] failed to remove gone device:', err instanceof Error ? err.message : err);
          });
          return;
        }
        if (!res.ok) {
          console.warn(`[push] dispatch to endpoint failed: ${res.status}`);
        }
      } catch (err) {
        console.warn('[push] dispatch error:', err instanceof Error ? err.message : err);
      }
    }),
  );
}
