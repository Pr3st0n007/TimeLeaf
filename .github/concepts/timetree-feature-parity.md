# TimeTree and TimeLeaf Feature Matrix

> **Audit cutoff:** 2026-07-31
> **Purpose:** product comparison and implementation map, not a commitment to copy every TimeTree capability. TimeLeaf remains a self-hosted family and small-team product. The explicit exclusions in [timeleaf-concept.md](timeleaf-concept.md#1-projektziel--scope) control scope.

## Method and source set

The TimeTree side is limited to TimeTree-owned product, pricing, public-calendar, news, and help properties. Availability can vary by country, account, operating system, and rollout cohort. In particular, a source that documents a control does not establish that it is present on every plan or client.

| ID | Official source | Used for |
| --- | --- | --- |
| TT-1 | [TimeTree product site](https://timetreeapp.com/intl/en/) | shared calendars, calendar views, product platforms |
| TT-2 | [TimeTree Help Center](https://support.timetreeapp.com/hc/en-us) | calendar, event, invitation, account, and device workflow documentation |
| TT-3 | [TimeTree Premium](https://timetreeapp.com/intl/en/premium) | paid-plan benefits and plan boundaries |
| TT-4 | [TimeTree Public Calendar](https://timetreeapp.com/intl/en/public-calendar) | public calendar creation, following, sharing, and publishing |
| TT-5 | [TimeTree News](https://timetreeapp.com/intl/en/news/) | dated announcements, including platform and feature rollout notes |
| TT-6 | [TimeTree Android listing](https://play.google.com/store/apps/details?id=works.jubilee.timetree) and [TimeTree iOS listing](https://apps.apple.com/app/timetree-shared-calendar/id835534296) | platform availability and store-described capabilities from the TimeTree publisher |
| TT-7 | [How to add a To-Do List](https://support.timetreeapp.com/hc/en-us/articles/900001090463-How-to-add-To-Do-List) | official event and memo To-Do List behavior |
| TT-8 | [Virtual Member released](https://timetreeapp.com/intl/en/newsroom/2024-07-16/veirtual-member-released) | virtual-member and birthday use cases |
The links above are the source index for the matrix. This avoids treating third-party comparison pages as product evidence. The audit intentionally records **not confirmed** where an official TimeTree source in this set did not confirm a feature. It does **not** turn that absence into a TimeLeaf requirement.

### Status key

- **Implemented**: present in the named current TimeLeaf paths.
- **Partial**: a useful subset exists; the missing subset is stated.
- **Absent**: no corresponding current implementation was found.
- **Out of scope**: intentionally excluded by the concept; not a parity defect.
- **Extension**: a TimeLeaf capability, rather than a confirmed TimeTree requirement.

### Plan and platform key

- **Free** and **Premium** describe the TimeTree offering category in the cited official material.
- **Public Calendar** describes the separate publishing surface, not a private-calendar entitlement.
- **Platform** means a client-specific capability. It must not be read as web, Android, and iOS parity.

## Matrix

| Area | TimeTree offering and category | TimeLeaf status and current evidence | Decision |
| --- | --- | --- | --- |
| Shared and private multiple calendars | **Free** private shared calendars and personal calendar organization are core product behavior. [TT-1](https://timetreeapp.com/intl/en/) [TT-2](https://support.timetreeapp.com/hc/en-us) | **Implemented.** Backend calendar membership and invitations: `packages/backend/src/calendars/`; web: `apps/web/src/components/calendar/CalendarSidebar.tsx`; Android: `data/repository/CalendarMembersRepository.kt`. | Core parity target. |
| Unified Home Calendar filtering and calendar reordering | TimeTree documents a Home Calendar style aggregate view and calendar selection controls; ordering behavior is client UX. **Free**, subject to rollout. [TT-1](https://timetreeapp.com/intl/en/) [TT-2](https://support.timetreeapp.com/hc/en-us) | **Partial.** Web calendar selection is in `CalendarSidebar.tsx` and `CalendarClient.tsx`; Android filter preferences are in `ui/calendar/CalendarFilterPrefs.kt`. No persisted drag reorder or dedicated unified Home Calendar model exists. | Useful UX follow-up, not an API parity blocker. |
| Create, edit, delete, recurring, and copy events | Core event flows are **Free**. [TT-1](https://timetreeapp.com/intl/en/) [TT-2](https://support.timetreeapp.com/hc/en-us) | **Implemented.** RRULE expansion, exceptions, scoped edits, copy, and delete: `packages/backend/src/events/events.service.ts`; web: `EventEditorDialog.tsx`, `RecurrenceEditor.tsx`, `SeriesEditorDialog.tsx`; Android: `util/RecurrenceRule.kt`, `ui/calendar/EventEditorDialog.kt`. | Core parity target. |
| Labels and event or calendar colors | Calendar/event color organization is documented as a core calendar feature. **Free**. [TT-1](https://timetreeapp.com/intl/en/) [TT-2](https://support.timetreeapp.com/hc/en-us) | **Implemented.** `label_color` shared contract: `packages/shared/src/schemas/event.schema.ts`; backend event persistence; web editor/client; Android `domain/model/Event.kt` and calendar UI. | Core parity target. |
| Public holidays | TimeTree provides platform-side holiday calendars in supported regions. **Free, platform and region specific.** [TT-2](https://support.timetreeapp.com/hc/en-us) | **Partial.** Android `DeviceCalendarOverlay` can display a device holiday calendar. There is no TimeLeaf-managed holiday feed or web holiday source. | Platform parity is partial; no native feed is required by the concept. |
| Time zones | TimeTree documents timezone-aware calendar behavior. **Free, platform specific presentation**. [TT-2](https://support.timetreeapp.com/hc/en-us) | **Implemented.** UTC persistence plus display preferences: `packages/backend/src/users/`, `packages/backend/src/db/migrations/004_simplify_timezones.sql`; web `apps/web/src/lib/timezones.ts`; Android `util/TimeUtils.kt`. | Core correctness requirement. |
| Memos or Keep, reorder, and memo-to-event conversion | TimeTree documents shared Keep or memo behavior and conversion from a memo into a dated event. **Free.** [TT-1](https://timetreeapp.com/intl/en/) [TT-2](https://support.timetreeapp.com/hc/en-us) | **Partial.** Shared memo CRUD: `packages/backend/src/memos/`; web `components/keep/KeepPanel.tsx`; Android `ui/keep/KeepScreen.kt`. Manual reorder and both memo-to-event and event-to-memo conversion flows are absent. | Reorder and conversion are optional UX work. |
| To-do lists and checklists | TimeTree officially supports To-Do Lists attached to events and memos. **Free.** [TT-7](https://support.timetreeapp.com/hc/en-us/articles/900001090463-How-to-add-To-Do-List) | **Partial extension.** TimeLeaf has standalone shared tasks, subtasks, and task comments in `packages/backend/src/tasks/`, web `TaskBoard.tsx`, and Android task UI. It has no embedded event or memo checklist. | Keep standalone tasks as an extension; embedded checklist parity is optional. |
| Shared photo albums | TimeTree shared photo albums are a **Free/core** calendar capability, distinct from Premium event file attachments. [TT-2](https://support.timetreeapp.com/hc/en-us) | **Partial.** Event attachments exist in `packages/backend/src/attachments/`, web `EventEditorDialog.tsx`, and Android event detail; no shared album or gallery model exists. | The concept excludes photo albums as a required feature. |
| Stickers | Sticker or animated decoration is a TimeTree client feature. **Free, platform specific**. [TT-2](https://support.timetreeapp.com/hc/en-us) | **Out of scope.** No sticker model or renderer. | Explicitly excluded by the concept. |
| Event Scan | TimeTree Event Scan is a scan-assisted event entry workflow. **Platform and rollout specific; official plan entitlement must be checked at release time.** [TT-5](https://timetreeapp.com/intl/en/news/) [TT-6](https://play.google.com/store/apps/details?id=works.jubilee.timetree) | **Absent.** No camera, OCR, or scan ingestion path. | Not required by the concept. |
| Email invitations, invite links, QR, and expiry | Email invitation is core private-calendar sharing. Link, QR, and expiry options are documented in TimeTree invitation flows where available. **Free, client-specific controls.** [TT-2](https://support.timetreeapp.com/hc/en-us) | **Partial.** Email invitation and acceptance: `packages/backend/src/calendars/calendars.routes.ts`; web `components/members/InviteInbox.tsx`; Android `data/repository/InvitesRepository.kt`. No public invite link, QR, or expiry. | Email flow is core; link/QR/expiry are optional. |
| Calendar and member limits | At this 2026-07-31 audit cutoff, official TimeTree limits are **20 calendars** and **500 members per calendar**; limits can change by plan or product policy. [TT-2](https://support.timetreeapp.com/hc/en-us) [TT-3](https://timetreeapp.com/intl/en/premium) | **Absent by design.** No product quota layer; PostgreSQL capacity and host resources define practical limits. | Self-hosted deployment decision, not a missing required feature. |
| Virtual members | TimeTree officially announced virtual members, including birthday-oriented use. **Free product feature.** [TT-8](https://timetreeapp.com/intl/en/newsroom/2024-07-16/veirtual-member-released) | **Absent.** `calendar_members` references real `users`; there is no non-login or birthday virtual-member model. | Missing optional collaboration capability; do not confuse it with TimeLeaf RSVP. |
| Public calendars, follow, copy, embed, administrator tools, and analytics | **Public Calendar** is a distinct TimeTree publishing surface with follow/share/embed and publisher tooling where offered. [TT-4](https://timetreeapp.com/intl/en/public-calendar) | **Out of scope.** No public ACL, follower model, embed renderer, publisher administration, or analytics in TimeLeaf. | Explicit concept exclusion; never report as a required private-calendar gap. |
| Event comments and chat | Shared event conversation is a core social calendar workflow. **Free**. [TT-1](https://timetreeapp.com/intl/en/) [TT-2](https://support.timetreeapp.com/hc/en-us) | **Implemented.** `packages/backend/src/events/event-comments.*`; web `EventDetailDialog.tsx`; Android `ui/event/EventDetailScreen.kt`. | Core parity target. |
| Activity feed | TimeTree activity/change history is a calendar UX feature. **Free, client specific.** [TT-2](https://support.timetreeapp.com/hc/en-us) | **Absent.** SSE change delivery exists in `packages/backend/src/sync/`, but no persisted activity-feed model or UI. | Optional; concept lists it as later work. |
| Reactions | Event reactions are a social interaction control. **Free, client specific.** [TT-2](https://support.timetreeapp.com/hc/en-us) | **Implemented.** `packages/backend/src/events/event-reactions.*`; web `EventDetailDialog.tsx`; Android `data/repository/ReactionsRepository.kt`. | Parity improvement. |
| Reminder, update, and message notifications | TimeTree supplies event reminders and calendar/message updates. **Free; delivery depends on device notification permission.** [TT-2](https://support.timetreeapp.com/hc/en-us) | **Partial.** Due task and recurring event dispatch: `packages/backend/src/notifications/reminder-dispatcher.ts`; inbox: `notifications.*`; web `NotificationBell.tsx`; Android `notifications/` and `push/`. Event/comment SSE exists, but a complete update/message notification policy is not yet modeled. | Reminder delivery is implemented; broader policy remains optional. |
| External calendars | TimeTree supports connected/imported external calendars on supported clients. **Platform specific.** [TT-2](https://support.timetreeapp.com/hc/en-us) | **Partial platform extension.** Android device-calendar import/overlay: `android/app/src/main/kotlin/com/timeleaf/data/devicecal/`; no backend Google/iCal sync. | The concept explicitly excludes third-party calendar sync. |
| Android and iOS widgets | TimeTree provides mobile widgets according to platform support. **Platform specific.** [TT-6](https://play.google.com/store/apps/details?id=works.jubilee.timetree) | **Android implemented; iOS absent.** Android `ui/widgets/AgendaWidget.kt`, `MonthCalendarWidget.kt`, `QuickAddWidget.kt`. | Android scope only; iOS is not a TimeLeaf client. |
| Apple Watch | TimeTree offers Apple Watch support where documented. **iOS/watchOS specific.** [TT-6](https://apps.apple.com/app/timetree-shared-calendar/id835534296) | **Out of scope.** No Apple-platform project. | Do not count against Android/web scope. |
| Web and tablet clients | TimeTree has web and tablet-capable experiences. **Platform specific.** [TT-1](https://timetreeapp.com/intl/en/) [TT-6](https://apps.apple.com/app/timetree-shared-calendar/id835534296) | **Web implemented** in `apps/web/`; Compose Android screens are the tablet-capable mobile client, but no separate tablet layout audit is claimed. | Web is in scope; tablet polish is follow-up. |
| Email/password authentication | TimeTree account login supports email-based account workflows. **Free.** [TT-2](https://support.timetreeapp.com/hc/en-us) | **Implemented.** Argon2id, RS256 access tokens, refresh-cookie rotation: `packages/backend/src/auth/`; web auth routes/pages; Android `data/auth/SessionStore.kt`. | Core security requirement. |
| Social login | TimeTree may expose provider login depending on client/region. **Platform/account specific.** [TT-2](https://support.timetreeapp.com/hc/en-us) | **Absent.** No OAuth/OIDC provider integration. | Not required by the concept. |
| Device transfer | TimeTree documents account and device-transfer workflows. **Platform/account specific.** [TT-2](https://support.timetreeapp.com/hc/en-us) | **Partial.** Normal TimeLeaf account login on another device accesses server-held calendars and data through the existing auth/sync flow; there is no separate transfer wizard or export flow. | Ordinary account sign-in already covers data portability. |
| Account deletion | TimeTree supplies account deletion/support workflows. **Free account lifecycle.** [TT-2](https://support.timetreeapp.com/hc/en-us) | **Implemented backend; UI partial.** `packages/backend/src/users/users.routes.ts` and `users.service.ts`; settings clients need a dedicated deletion UX audit. | Keep endpoint covered by auth/retention policy. |
| No advertising | **Premium** includes ad-free use. [TT-3](https://timetreeapp.com/intl/en/premium) | **Extension.** TimeLeaf is self-hosted and has no advertising subsystem. | Not a tier to reproduce. |
| File attachments | **Premium** benefit in TimeTree product material. [TT-3](https://timetreeapp.com/intl/en/premium) | **Implemented extension.** Local attachment storage, authorization, and clients are in `packages/backend/src/attachments/`, web editor, and Android event detail. | Existing capability; photo albums remain excluded. |
| Vertical and hourly calendar view | TimeTree offers a Premium vertical-view benefit. [TT-3](https://timetreeapp.com/intl/en/premium) | **Implemented.** Web `CalendarClient.tsx` provides `timeGridWeek`, `timeGridThreeDay`, and `timeGridDay`; Android provides `ui/calendar/WeekView.kt`. | Existing capability; no new Premium tier is implied. |
| Pinning | **Premium** event pinning benefit. [TT-3](https://timetreeapp.com/intl/en/premium) | **Implemented extension.** `events.pinned`, migration `011_event_pinned.sql`, web pinned sort, Android event model. | Existing local enhancement. |
| Premium support | **Premium** support entitlement. [TT-3](https://timetreeapp.com/intl/en/premium) | **Not applicable.** Self-hosted operations are documented in `infrastructure/` and the concept operations section. | No hosted support tier is planned. |

## TimeLeaf extensions and non-requirements

### Explicit TimeLeaf extensions

1. **RSVP and attendee records are a TimeLeaf extension.** The API has real attendee listing and response endpoints in `packages/backend/src/events/events.routes.ts`, the shared attendee schemas in `packages/shared/src/schemas/event.schema.ts`, and member-safe validation in `events.service.ts`. No official TimeTree source in the source set confirmed a standalone RSVP or attendee-list feature with this contract. Do not describe RSVP as confirmed TimeTree parity.
2. **Optimistic-lock conflict handling** is a TimeLeaf extension: `version` based event/task writes, `ConflictError`, Android mutation queue, and web `ConflictDialog.tsx` are deliberate offline-safe behavior.
3. **Shared tasks, subtasks, and task comments** are TimeLeaf collaboration features, not a confirmed TimeTree feature requirement.
4. **Self-hosting, local PostgreSQL, Caddy, backup/restore, and no advertising** are TimeLeaf product differentiators.
5. **Local event attachments** are implemented beyond the concept baseline. They are not evidence that photo albums or a Premium tier must be built.

### Intentional exclusions that must not be converted into defects

The concept explicitly excludes public calendars, third-party calendar sync, photo albums/file-storage dependency as a required scope, stickers, advertising, and a Premium tier. Apple Watch and iOS-specific work are outside the agreed Android/web stack. These rows remain visible in the matrix for product awareness, but they are not implementation acceptance criteria.

## Current backend/shared audit notes

This audit aligns the matrix with the code rather than the former proposal document:

- Event responses now carry `reminder_offsets`; create and update reject `end_at <= start_at` before the database check. See `packages/shared/src/schemas/event.schema.ts` and `packages/backend/src/events/events.service.ts`.
- Attendee list and mutation authorization are member-safe. A target must be an accepted member of the event calendar; unauthorized event reads remain membership-protected.
- Reminder delivery has durable claim/retry state in migration `packages/backend/src/db/migrations/012_recurrence_and_reminder_delivery.sql` and lifecycle startup in `packages/backend/src/server.ts`.
- Public Calendar, social login, QR invite links, and provider calendar sync have no hidden backend placeholder. Virtual members and platform holiday feeds are documented gaps, not falsely marked complete.
