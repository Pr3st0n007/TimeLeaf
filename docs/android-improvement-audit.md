# TimeLeaf Android Improvement Audit

**Audit date:** 2026-10-31
**Scope:** Android app source, local tests, and backend/shared contracts only where needed. No application code, dependencies, or configuration were changed. No production service or real credential was used.

## Executive summary

The five highest-value improvements are:

1. **Make conflict resolution user-visible and durable.** Event conflicts currently default to server-wins without asking; task conflicts are emitted and stored in a ViewModel, but no screen presents the resolution UI.
2. **Make offline event creation idempotent and honestly report local saves.** A failed request leaves a dirty event in Room while the editor reports failure; retrying the same create can enqueue another event.
3. **Expose pending and failed task sync.** Task edits are staged locally, but generic queue failures are swallowed and task cards do not show pending state.
4. **Preserve in-progress drafts through configuration changes.** Event/task editor visibility and fields use `remember`, so rotation can close the editor and discard entered data.
5. **Give calendar load failures a visible retry path.** Calendar refresh failures are logged rather than shown; an empty or stale calendar can look like a successful empty result.

Other verified improvement areas include DST-gap handling, timezone-aware due-date filters, week-view overflow accessibility, notification-permission timing, and task ordering. Recurring-event timezone behavior is an explicit product decision rather than a confirmed defect.

## Coverage and verification limits

| Journey | Implementation reviewed | Existing test coverage reviewed | Verification limits |
|---|---|---|---|
| Setup, login, session restore/expiration, logout | `MainActivity`, `SetupScreen`, `LoginScreen`, `SplashScreen`, `SessionStore`, `TokenRefreshCoordinator`, `SettingsScreen` | `LoginErrorMessageTest`, `RegisterViewModelTest`, `SessionRefreshTest` | Unit suite could not start; no device available for lifecycle/auth UI verification. |
| Calendar navigation, date selection, search, event create/edit/delete | `CalendarScreen`, `EventEditorDialog`, `EventComposer`, `EventRepository`, `CreateEventUseCase` | `DesignRenderingTest`, `EventRepositoryTest`, `CreateEventUseCaseTest`, `MonthCellLayoutTest`, `WeekViewLayoutTest`, `EventUrlTest` | No runtime/API verification. No generated screenshot was available from this run. |
| Recurrence, all-day dates, time zones, DST | `RecurrenceRule`, event editor/repository, calendar date-span helpers; event schema/service checked for recurrence contract | `RecurrenceRuleTest`, `EventRepositoryTest`, `WeekViewLayoutTest`, `TimeUtilsTest` | Recurrence test explicitly covers UTC instants across a device timezone change, not local wall-time behavior over DST. A Java time-zone probe confirmed gap normalization; app UI behavior was not run. |
| Task creation/edit/completion/filter/sort/due dates | `TaskBoardScreen`, `TaskListViewModel`, `TaskEditorDialog`, `TaskRepository`, `TaskDao` | `TaskListViewModelTest`, `TaskDaoTest`, `TaskRepositoryTest`, `TaskOccurrencesTest` | Unit suite could not start; no device/keyboard/font-scale verification. |
| Shared calendars, invitations, permission-limited actions | `CalendarDetailScreen`, `CalendarsScreen`, `InvitesScreen`, member/invite repositories | `CalendarDetailRoleInferenceTest`, `CalendarMembersRepositoryTest`, `InvitesRepositoryTest`, `CalendarAssignmentsTest` | No live service or multi-account verification. |
| Offline mutations, reconnect, sync failures, conflicts | `MutationQueue`, `SyncRepository`, `SyncWorker`, `ForegroundSyncObserver`, conflict event bus and ViewModel | `SyncRepositoryTest`, `ForegroundSyncObserverTest`, `SseSyncClientTest`, `SseSyncClientBackoffTest`, task repository tests | No network/backend test was run. Conflict UI wiring is absent in the reviewed UI source. |
| Reminders, notification permission, notification navigation | `MainActivity`, `ReminderReceiver`, `ReminderScheduler`, push and notification screens | `ReminderSchedulerTest`, `PushReceiverTest`, `PushRegistrationTest`, `PushPayloadTest`, `NotificationRepositoryTest` | No device permission, alarm/Doze, notification-tap, or UnifiedPush verification. |
| Accessibility, layout, restoration, themes | Compose screens, calendar/week affordances, theme and `DesignRenderingTest` | Existing rendering tests include multiple widths, light/dark, font-scale, semantics, and bounds scenarios | No emulator/device was available (`adb` is not installed); no TalkBack or manual visual inspection was performed. Rendering tests were blocked before execution. |

## Prioritized findings

### 1. 409 conflicts do not reach a user-resolution flow

**Category:** Functional defect · **Priority:** P1 · **Confidence:** 10/10

**Impact and reproduction:** With a stale version, edit an event on another client and then sync the local edit. `MutationQueue.flushEvents` sends a conflict to `ConflictResolver`, whose default event strategy marks the local row clean; the subsequent pull can replace the local edit with server data. For tasks, the queue emits `TaskConflictEvent` and `TaskListViewModel` stores it in `pendingConflict`, but `TaskBoardScreen` does not collect that state or call `ConflictDialog`. The task change therefore has no user-facing resolution path; the bus is also a non-replaying `SharedFlow`, so a conflict emitted while no collector is active is not durable.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/data/sync/MutationQueue.kt:200-213,338-374,424-460`; `android/app/src/main/kotlin/com/timeleaf/data/sync/ConflictResolver.kt:17-41`; `android/app/src/main/kotlin/com/timeleaf/data/sync/ConflictEventBus.kt:32-37`; `android/app/src/main/kotlin/com/timeleaf/ui/tasks/TaskListViewModel.kt:120-121,187-192,213-230`; `android/app/src/main/kotlin/com/timeleaf/ui/tasks/TaskListScreen.kt:45-52`; `android/app/src/main/kotlin/com/timeleaf/ui/conflict/ConflictDialog.kt:14-53`.

**Smallest effective improvement:** Persist conflict state with the pending mutation and connect it to an active Tasks/Calendar resolution surface. Do not clear the local event mutation until the user chooses; on either choice, refresh the winning entity and use the server version for any client-wins retry.

**Acceptance / verification:** Simulate event and task 409 responses with two distinct local/server values. Verify a conflict remains available after navigation/backgrounding, both choices update Room correctly, client-wins retries with the returned version, and server-wins refreshes the entity. Add repository and Compose semantic tests.

**Effort:** L. **Dependencies:** conflict payload/domain contract and durable pending-mutation state. **Regression risks:** duplicate retries, series-scope conflicts, and overwriting a newer server version.

### 2. Retrying an offline event create can enqueue duplicates

**Category:** Functional defect · **Priority:** P1 · **Confidence:** 10/10

**Impact and reproduction:** Create an event offline and press Save. `CreateEventUseCase` inserts a dirty Room row before the API call, then rethrows the network exception. `EventEditorDialog` renders a create-failed error and leaves the form open. Pressing Save again creates a fresh UUID and another dirty row; both can later be replayed as separate server events. Even without retry, the displayed failure does not explain that the event is already saved locally and queued.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/domain/usecase/CreateEventUseCase.kt:33-63,65-88`; `android/app/src/main/kotlin/com/timeleaf/ui/calendar/EventEditorDialog.kt:709-728`; `android/app/src/test/kotlin/com/timeleaf/domain/usecase/CreateEventUseCaseTest.kt:23-32` verifies that the failed request leaves a dirty row, but does not cover retrying the same draft.

**Smallest effective improvement:** Treat the successful local Room write as a saved draft, return its stable local ID and sync state, and show clear “saved on this device / waiting to sync” feedback. Make repeated submission of the same draft idempotent or prevent a second pending create.

**Acceptance / verification:** Simulate an offline create followed by retry/recomposition and reconnect. Verify exactly one local row and one server event result, the editor does not label a persisted draft as unsaved, and a rejected create has a distinct actionable error.

**Effort:** M. **Dependencies:** local-save result/status presentation. **Regression risks:** attachment and attendee uploads must still be associated with the canonical event after server ID replacement.

### 3. Task mutations can stay pending or fail without visible sync state

**Category:** Usability / functional reliability · **Priority:** P2 · **Confidence:** 9/10

**Impact and reproduction:** Complete or edit a task while offline. `TaskRepository` writes the updated task as dirty and invokes the mutation queue. Generic failures in `MutationQueue.flushTasks` are caught; the task is kept dirty, but `Task` does not expose a dirty/sync state and `TaskCard` does not show one. `SyncWorker` can consequently report its run successful after the queue swallowed a per-item failure, while the task remains unsynced until a later periodic attempt. Users cannot distinguish “saved locally” from “confirmed on server” or tell that a permanent rejection needs attention.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/data/repository/TaskRepository.kt:96-110,145-180`; `android/app/src/main/kotlin/com/timeleaf/data/sync/MutationQueue.kt:323-423`; `android/app/src/main/kotlin/com/timeleaf/data/sync/SyncWorker.kt:34-54`; `android/app/src/main/kotlin/com/timeleaf/domain/model/Task.kt:5-27`; `android/app/src/main/kotlin/com/timeleaf/ui/tasks/TaskListScreen.kt:223-237,TaskCard`.

**Smallest effective improvement:** Surface per-item pending, retrying, and needs-attention states in the task list, and provide a user-triggered retry for recoverable failures. Preserve offline-first local success; avoid presenting a queued change as server-confirmed.

**Acceptance / verification:** With a fake API, verify offline update is visible as pending, successful replay clears pending, transient failure remains retryable, and a permanent rejection remains visible with recovery guidance. Add a Compose semantics test for the status.

**Effort:** M. **Dependencies:** repository sync-state model and queue failure classification. **Regression risks:** frequent background state changes, duplicate status announcements, and false failure indicators during expected offline use.

### 4. Rotation can close editors and discard unsaved drafts

**Category:** Usability / data-loss risk · **Priority:** P2 · **Confidence:** 9/10

**Impact and reproduction:** Open a new event or task, enter a title and other fields, then rotate the device or trigger Activity recreation. Editor visibility and draft values are held in ordinary `remember` state, not saveable state or a draft ViewModel. `showEventEditor` / `showEditor` and the fields are recreated with their initial values, so the editor can disappear and the draft is lost.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt:79-85`; `android/app/src/main/kotlin/com/timeleaf/ui/calendar/EventEditorDialog.kt:345-351`; `android/app/src/main/kotlin/com/timeleaf/ui/tasks/TaskListScreen.kt:48-50`; `android/app/src/main/kotlin/com/timeleaf/ui/tasks/TaskEditorDialog.kt:86-95`. Rendering tests exercise font sizes and dimensions, but no editor-draft restoration test was found.

**Smallest effective improvement:** Hoist the active draft and editor destination into saveable state or a screen-scoped ViewModel. Clear the draft only after successful local save or explicit discard.

**Acceptance / verification:** Use `StateRestorationTester` to recreate event/task editor state after editing multiple fields; verify values, selected calendar/date, and edit target persist, then verify save/dismiss clears state. Confirm on-device rotation when a device is available.

**Effort:** M. **Dependencies:** saved-state representation for dates, enums, and recurrence state. **Regression risks:** restoring stale entity data or accidentally resurrecting a draft after explicit cancellation.

### 5. Calendar refresh failures are invisible and have no in-screen retry

**Category:** Usability / functional reliability · **Priority:** P2 · **Confidence:** 9/10

**Impact and reproduction:** Open the calendar with no cached events while offline or while the calendar endpoint returns an error. `CalendarScreen` catches the exception and logs it; `EventRepository.refresh` logs per-calendar failures and continues. The calendar screen has no refresh/error state or retry control, so an empty result can be mistaken for “no events.” The manual “Sync Now” action exists under Settings, but is not available on the affected screen.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt:183-217,253-285`; `android/app/src/main/kotlin/com/timeleaf/data/repository/EventRepository.kt:84-101`; `android/app/src/main/kotlin/com/timeleaf/ui/settings/SettingsScreen.kt:157-168`.

**Smallest effective improvement:** Keep cached data visible, expose a compact loading/error state with an in-screen Retry action, and distinguish an empty calendar from a failed fetch. Retry the current visible window without clearing local rows.

**Acceptance / verification:** Test empty-success, cached-data-plus-failure, and retry-success cases with a fake API. Verify cached entries remain visible, error state is announced, Retry re-requests the current window, and a true empty state remains distinct.

**Effort:** S/M. **Dependencies:** a refresh result/state from the repository. **Regression risks:** duplicate concurrent refreshes and flicker when navigating between months.

### 6. A valid-looking event time can silently move across a DST gap

**Category:** Functional defect · **Priority:** P2 · **Confidence:** 9/10

**Impact and reproduction:** Create an event in `America/New_York` on 2026-03-08 at 02:30. The editor converts the chosen `LocalDateTime` with `atZone(zone)`. Java resolves this nonexistent wall time to 03:30, so the saved event can differ by an hour from the time the user selected. In the fall overlap, the same conversion silently chooses one of two valid offsets. A local JDK probe confirmed `2026-03-08T02:30` becomes `2026-03-08T03:30-04:00`; this was not an app runtime test.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/ui/calendar/EventEditorDialog.kt:534-539`; `android/app/src/test/kotlin/com/timeleaf/data/repository/EventRepositoryTest.kt:112-136` covers UTC recurrence across a device timezone change, not editor gap/overlap input.

**Smallest effective improvement:** Before saving, use the selected zone’s rules to detect zero or multiple valid offsets. Explain nonexistent times and ask users to choose a valid time; for overlaps, make the earlier/later offset explicit or clearly state the selected offset.

**Acceptance / verification:** Add tests for a spring gap and autumn overlap in at least `America/New_York` and `Europe/Berlin`. Verify no silently shifted save and that the chosen overlap instant is displayed consistently after reopening.

**Effort:** M. **Dependencies:** product choice for the overlap prompt. **Regression risks:** all-day UTC handling and server timestamp consistency must remain unchanged.

### 7. “Today” task filters use the device timezone, not the app display timezone

**Category:** Functional defect / usability · **Priority:** P2 · **Confidence:** 8/10

**Impact and reproduction:** Set the app’s display timezone to a zone different from the device and use Today, Overdue, or Next 7 Days near midnight. `TaskListViewModel` computes `today` using `LocalDate.now()` (device default zone), while calendar and event screens use the configured display zone. A task can therefore appear in the wrong date filter for the timezone the app displays.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/ui/tasks/TaskListViewModel.kt:161-164`; calendar uses `LocalUserPreferences.current.displayZone()` in `android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt:79-80`; the user contract includes timezone preferences in `packages/shared/src/schemas/user.schema.ts:26-30`.

**Smallest effective improvement:** Derive the task filter’s current date from the same configured display zone used by the calendar; update it when the preference or date boundary changes.

**Acceptance / verification:** Inject a fixed clock and zones on opposite sides of midnight. Verify Today/Overdue/Next 7 Days agree with the selected app zone, including after a timezone preference change.

**Effort:** S/M. **Dependencies:** make the display zone available to the ViewModel or pass it into filter state. **Regression risks:** preserving date-only task semantics and updating the filter at midnight.

### 8. Week-view “more” affordance is a small, unlocalized text target

**Category:** Accessibility · **Priority:** P2 · **Confidence:** 9/10

**Impact and reproduction:** In a crowded week, tap the `+N more` text in the all-day strip to open hidden events/tasks. It is a bare clickable `Text` with a small label style, no 48dp minimum target, and a hard-coded English string. It is difficult to hit and may not announce the date/count context clearly to TalkBack or users in other locales.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/ui/calendar/WeekView.kt:430-435`. The month view offers a separate accessible path by making the day cell itself clickable (`android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt:1044-1047`); this does not repair the week-strip target.

**Smallest effective improvement:** Use a localized button/control with at least a 48dp hit area and a semantic label such as “Show 4 more items for Tuesday, October 27.”

**Acceptance / verification:** Compose test asserts a localized click action and a minimum 48dp touch bound, then verifies activation opens the complete overflow list. Manually test with TalkBack and large font on-device.

**Effort:** S. **Dependencies:** localized plural/date resources. **Regression risks:** added row height in an already dense week layout.

### 9. Notification permission is requested before the user reaches a reminder action

**Category:** Usability / feature reliability · **Priority:** P2 · **Confidence:** 9/10

**Impact and reproduction:** On Android 13+, launch the app for the first time and deny notification permission. `AppPermissionRequest` asks at the root of `MainActivity`, before the user reaches setup or a reminder feature, and ignores the callback. Later, `ReminderReceiver` silently returns when permission is absent. Users can configure reminders without understanding that notifications are blocked; the reviewed Settings screen has no notification-permission recovery entry.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/ui/MainActivity.kt:344-362`; `android/app/src/main/kotlin/com/timeleaf/notifications/ReminderReceiver.kt:43-52`; `android/app/src/main/kotlin/com/timeleaf/ui/settings/SettingsScreen.kt:125-178`.

**Smallest effective improvement:** Request notification permission contextually when a user enables reminders, explain why it is needed, and retain an in-app permission state with a link to system settings after denial.

**Acceptance / verification:** Instrument permission granted/denied/“don’t ask again” cases. Verify no premature prompt, clear reminder-specific guidance, and a reachable recovery action; verify a granted permission still posts and opens the correct event.

**Effort:** S/M. **Dependencies:** permission state in reminder/settings UI. **Regression risks:** notification scheduling before permission grant and Android-version-specific permission behavior.

### 10. Task list has no sort control and places undated tasks first

**Category:** Usability / feature opportunity · **Priority:** P2 · **Confidence:** 9/10

**Impact and reproduction:** Open Tasks with both dated and undated tasks. `TaskRepository.observeTasks` reads `TaskDao.getAllTasks()`, whose `ORDER BY dueDate ASC` places SQL `NULL` values before dated values. The screen renders that order and exposes filters but no sort control, so tasks without due dates can precede work with imminent deadlines.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/data/db/dao/TaskDao.kt:7-10`; `android/app/src/main/kotlin/com/timeleaf/data/repository/TaskRepository.kt:39-43`; `android/app/src/main/kotlin/com/timeleaf/ui/tasks/TaskListScreen.kt:109-157,223-237`. The DAO’s separate `observeAll` query already uses an explicit nulls-last ordering at `android/app/src/main/kotlin/com/timeleaf/data/db/dao/TaskDao.kt:13-33`, but the repository observation path does not use it.

**Smallest effective improvement:** Apply an explicit default ordering with undated tasks last. As an optional enhancement, add a small sort menu for due date, priority, and recent update rather than adding more filter chips.

**Acceptance / verification:** DAO/repository tests verify deterministic ordering with null due dates, equal dates, and priorities; Compose tests verify the selected sort label and that changing it reorders results.

**Effort:** S for ordering; M for user-selectable sorting. **Dependencies:** decide supported sort modes. **Regression risks:** maintaining filter behavior and stable order for equal values.

### 11. Recurring-event wall-time semantics should be made explicit

**Category:** Feature opportunity · **Priority:** P2 · **Confidence:** 9/10 for current behavior; expected behavior is a product decision

**Impact and precise hypothesis:** Event creation converts the selected local time to an instant, then local recurrence expansion explicitly uses UTC. A weekly event entered at 09:00 before a daylight-saving change therefore stays at the same UTC instant and can appear at 10:00 local afterward. The existing test explicitly expects UTC instants to survive a device timezone change, so this is not reported as a defect if UTC-anchored recurrence is intentional. The event contract carries start/end instants and an RRULE but no event timezone.

**Evidence:** `android/app/src/main/kotlin/com/timeleaf/ui/calendar/EventEditorDialog.kt:534-539`; `android/app/src/main/kotlin/com/timeleaf/data/repository/EventRepository.kt:50-63`; `android/app/src/test/kotlin/com/timeleaf/data/repository/EventRepositoryTest.kt:112-136`; `packages/shared/src/schemas/event.schema.ts:31-36`.

**Smallest effective improvement:** Document and expose whether a recurring event follows a fixed UTC instant or a local wall-clock time. If local wall time is intended, add an event timezone to the shared contract and use it consistently in backend expansion and Android display/expansion.

**Acceptance / verification:** First agree on expected behavior. Then test a weekly 09:00 event across spring-forward and fall-back in a named zone, and verify backend, Android calendar, editor reopen, and all-day behavior agree.

**Effort:** L if local-time semantics are selected. **Dependencies:** product decision and likely API/schema migration. **Regression risks:** cross-client recurrence consistency, existing series interpretation, and timezone changes while traveling.

## Implementation roadmap

**Immediate fixes:** Wire durable event/task conflict resolution; correct offline create retry/idempotency and success feedback; expose task queue pending/rejection state.

**Near-term improvements:** Preserve event/task drafts across Activity recreation; add calendar error/retry feedback; validate DST gap/overlap times; use the app timezone for task date filters; improve the week overflow target and contextual notification permission flow; make undated task ordering explicit.

**Optional enhancements:** Add task sort choices. Decide recurring-event time semantics before changing recurrence persistence or expanding the shared API.

## Checks run and remaining manual checks

- Read the Android UI and implementation skill files, inspected the cited Android source and relevant tests, and checked shared/backend recurrence contracts where timezone semantics required it.
- Ran `adb devices -l`: blocked because `adb` is not installed. `ANDROID_HOME` and `ANDROID_SDK_ROOT` are unset.
- Ran `cd android && ./gradlew :app:testDebugUnitTest --console=plain`: blocked before compilation because Gradle requires a Java 17 toolchain and no toolchain download URL is configured; the available runtime is Java 27. No Android tests ran.
- Ran a local JDK time-zone probe for `America/New_York`: confirmed 2026-03-08 02:30 resolves to 03:30 and 2026-11-01 01:30 has two valid offsets. This confirms Java time-zone behavior only, not app runtime behavior.
- No production/backend connectivity check was made. No generated screenshots were available to inspect, and no visual, TalkBack, permission-dialog, rotation, notification, or emulator/device verification was performed.

Manual verification remains for TalkBack/focus order, 48dp bounds on-device, large fonts and small screens, rotation/IME/insets, notification grant/denial and deep links, alarms/Doze, DST event creation, and reconnect/conflict behavior with two accounts/devices.
