import { config } from '../config.js';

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
