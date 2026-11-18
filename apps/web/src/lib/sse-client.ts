export type SseEventType = 'calendar_event_updated' | 'task_updated' | 'notification_created' | 'connected' | 'calendar_deleted' | 'calendar_updated' | 'membership_changed';

export interface SseMessage {
  type: SseEventType;
  payload?: unknown;
}

type SseHandler = (message: SseMessage) => void;
type SseOpenHandler = () => void;

interface SseClientOptions {
  refreshAccessToken?: () => Promise<string | null>;
}

export class SseClient {
  private eventSource: EventSource | null = null;
  private handlers = new Set<SseHandler>();
  private openHandlers = new Set<SseOpenHandler>();
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private accessToken: string;
  private baseUrl: string;
  private refreshAccessToken?: () => Promise<string | null>;
  private reconnectDelayMs = 5000;
  private readonly maxReconnectDelayMs = 60000;

  constructor(baseUrl: string, accessToken: string, options: SseClientOptions = {}) {
    this.baseUrl = baseUrl;
    this.accessToken = accessToken;
    this.refreshAccessToken = options.refreshAccessToken;
  }

  connect(): void {
    if (this.eventSource) return;
    if (!this.accessToken) return;
    const url = `${this.baseUrl}/api/v1/sync/stream?token=${encodeURIComponent(this.accessToken)}`;
    this.eventSource = new EventSource(url);

    this.eventSource.onmessage = (ev) => {
      try {
        const msg = JSON.parse(ev.data) as SseMessage;
        this.handlers.forEach((h) => h(msg));
      } catch {
        // ignore parse errors
      }
    };

    this.eventSource.onerror = () => {
      this.eventSource?.close();
      this.eventSource = null;
      this.scheduleReconnect();
    };

    this.eventSource.onopen = () => {
      this.reconnectDelayMs = 5000;
      this.openHandlers.forEach((handler) => handler());
    };
  }

  private scheduleReconnect(): void {
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
    }

    const delay = this.reconnectDelayMs;
    this.reconnectTimer = setTimeout(async () => {
      const refreshedToken = this.refreshAccessToken ? await this.refreshAccessToken() : null;
      if (refreshedToken) {
        this.accessToken = refreshedToken;
        this.connect();
        return;
      }

      if (this.refreshAccessToken) {
        this.scheduleReconnect();
        return;
      }

      this.connect();
    }, delay);

    this.reconnectDelayMs = Math.min(this.reconnectDelayMs * 2, this.maxReconnectDelayMs);
  }

  disconnect(): void {
    if (this.reconnectTimer) clearTimeout(this.reconnectTimer);
    this.eventSource?.close();
    this.eventSource = null;
  }

  onMessage(handler: SseHandler): () => void {
    this.handlers.add(handler);
    return () => this.handlers.delete(handler);
  }

  onOpen(handler: SseOpenHandler): () => void {
    this.openHandlers.add(handler);
    return () => this.openHandlers.delete(handler);
  }

  updateToken(token: string): void {
    this.accessToken = token;
    if (this.eventSource) {
      this.disconnect();
      this.connect();
    } else if (token) {
      // No active connection yet — now that we have a token, establish one
      this.connect();
    }
  }
}
