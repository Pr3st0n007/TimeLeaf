export type SseEventType = 'calendar_event_updated' | 'task_updated' | 'notification_created' | 'connected';

export interface SseMessage {
  type: SseEventType;
  payload?: unknown;
}

type SseHandler = (message: SseMessage) => void;

export class SseClient {
  private eventSource: EventSource | null = null;
  private handlers = new Set<SseHandler>();
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private accessToken: string;
  private baseUrl: string;

  constructor(baseUrl: string, accessToken: string) {
    this.baseUrl = baseUrl;
    this.accessToken = accessToken;
  }

  connect(): void {
    if (this.eventSource) return;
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
      this.reconnectTimer = setTimeout(() => this.connect(), 5000);
    };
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

  updateToken(token: string): void {
    this.accessToken = token;
    if (this.eventSource) {
      this.disconnect();
      this.connect();
    }
  }
}
