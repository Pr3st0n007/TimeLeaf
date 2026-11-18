"use client";

import { useEffect, useRef } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { SseClient } from "@/lib/sse-client";
import { useAuthStore } from "@/store/auth.store";
import { resolveInternalApiUrl } from "@/lib/internal-api-url";
import { getApiClient } from "@/lib/api";
import type { User } from "@timeleaf/shared";

type SsePayload = Record<string, unknown>;

function resolveApiBase(): string {
  if (typeof window !== "undefined") return "";
  return resolveInternalApiUrl();
}

function payloadString(payload: SsePayload, ...keys: string[]): string | undefined {
  if (!payload) return undefined;
  for (const key of keys) {
    const value = payload[key];
    if (typeof value === "string") return value;
  }
  return undefined;
}

export function SyncProvider({ children }: { children: React.ReactNode }) {
  const queryClient = useQueryClient();
  const accessToken = useAuthStore((state) => state.accessToken);
  const setUser = useAuthStore((state) => state.setUser);
  const sseRef = useRef<SseClient | null>(null);

  useEffect(() => {
    const apiBase = resolveApiBase();
    const invalidateCalendars = () => {
      queryClient.invalidateQueries({ queryKey: ["calendars"] });
      queryClient.invalidateQueries({ queryKey: ["calendars", "invites", "pending"] });
    };
    const invalidateMemos = (calendarId?: string) => {
      queryClient.invalidateQueries({ queryKey: calendarId ? ["memos", calendarId] : ["memos"] });
    };
    const invalidateEventComments = (eventId?: string) => {
      queryClient.invalidateQueries({ queryKey: eventId ? ["event-comments", eventId] : ["event-comments"] });
    };
    const invalidateReactions = (eventId?: string) => {
      queryClient.invalidateQueries({ queryKey: eventId ? ["event-reactions", eventId] : ["event-reactions"] });
    };
    const refreshNotifications = () => {
      queryClient.invalidateQueries({ queryKey: ["notifications"] });
    };

    const refreshFn = async (): Promise<string | null> => {
      return getApiClient().refreshAccessToken();
    };

    const client = new SseClient(apiBase, "", { refreshAccessToken: refreshFn });
    sseRef.current = client;
    const unsubscribe = client.onMessage((message) => {
      const { type, payload } = message as { type: string; payload: SsePayload };
      const calendarId = payloadString(payload, "calendar_id", "calendarId");
      const eventId = payloadString(payload, "event_id", "eventId");

      switch (type) {
        case "calendar_event_updated":
          queryClient.invalidateQueries({ queryKey: ["events"] });
          queryClient.invalidateQueries({ queryKey: ["event"] });
          queryClient.invalidateQueries({ queryKey: ["event-attendees"] });
          queryClient.invalidateQueries({ queryKey: ["event-permissions"] });
          invalidateEventComments();
          invalidateReactions();
          break;
        case "task_updated":
          queryClient.invalidateQueries({ queryKey: ["tasks"] });
          queryClient.invalidateQueries({ queryKey: ["task-subtasks"] });
          queryClient.invalidateQueries({ queryKey: ["task-comments"] });
          break;
        case "comment.upserted":
        case "comment.deleted":
          invalidateEventComments(eventId);
          break;
        case "reaction.changed":
          invalidateReactions(eventId);
          break;
        case "calendar_updated":
          invalidateCalendars();
          queryClient.invalidateQueries({ queryKey: ["events"] });
          invalidateMemos(calendarId);
          break;
        case "calendar_deleted":
        case "membership_changed":
          queryClient.invalidateQueries({ queryKey: ["people"] });
          queryClient.invalidateQueries({ queryKey: ["groups"] });
          queryClient.invalidateQueries({ queryKey: ["event"] });
          invalidateCalendars();
          queryClient.invalidateQueries({ queryKey: ["events"] });
          queryClient.invalidateQueries({ queryKey: ["tasks"] });
          invalidateMemos(calendarId);
          if (type === "membership_changed") {
            void getApiClient().get<User>("/api/v1/users/me").then((response) => {
              if (response.data) setUser(response.data);
            });
          }
          break;
        case "notification_created":
        case "connected":
          refreshNotifications();
          queryClient.invalidateQueries({ queryKey: ["calendars", "invites", "pending"] });
          break;
        default:
          break;
      }
    });
    const unsubscribeOpen = client.onOpen(refreshNotifications);

    return () => {
      unsubscribe();
      unsubscribeOpen();
      client.disconnect();
      sseRef.current = null;
    };
  }, [queryClient, setUser]);

  useEffect(() => {
    if (!sseRef.current || !accessToken) return;
    sseRef.current.updateToken(accessToken);
  }, [accessToken]);

  return <>{children}</>;
}
