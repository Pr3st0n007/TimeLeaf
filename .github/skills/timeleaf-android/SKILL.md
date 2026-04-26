---
name: timeleaf-android
description: "Implement the TimeLeaf Android app (Phase 3). Use when building Kotlin Compose screens, Room database, WorkManager sync jobs, offline mutation queue, ntfy push integration, or APK build pipeline. Triggers: kotlin compose, room database, workmanager, offline sync, offline-first, mutation queue, conflict dialog android, ntfy UnifiedPush, APK sideload, android build, session management android, token storage, calendar screen android, task screen android."
argument-hint: "Which Android feature or layer to implement."
---

# TimeLeaf Android — Phase 3

## Project Reference
Full spec in [.github/concepts/timeleaf-concept.md](../../concepts/timeleaf-concept.md) — sections A (ADR-003), C (API), D Phase 3.

## Stack
- **Language**: Kotlin 2.x
- **UI**: Jetpack Compose (BOM current stable)
- **Architecture**: Clean Architecture — data / domain / ui layers
- **Local DB**: Room + Kotlin Coroutines
- **Networking**: Ktor Client (or Retrofit 2.x) — team preference
- **Background sync**: WorkManager
- **Session storage**: EncryptedSharedPreferences (Jetpack Security)
- **DI**: Hilt
- **Push**: ntfy.sh client library for UnifiedPush (no Google Play Services)
- **RRULE**: `dmfs/lib-recur` Kotlin library for recurrence expansion

## Folder Structure

```
android/app/src/main/
├── data/
│   ├── db/
│   │   ├── TimeLeafDatabase.kt    # Room DB, version migrations
│   │   ├── dao/                   # EventDao, TaskDao, CalendarDao
│   │   └── entity/                # Room @Entity classes (EventEntity, TaskEntity, ...)
│   ├── network/
│   │   ├── ApiClient.kt           # Ktor/Retrofit setup, token interceptor
│   │   ├── dto/                   # Request/response data classes
│   │   └── AuthService.kt
│   ├── repository/
│   │   ├── EventRepository.kt     # merges Room + API, exposes Flow<List<Event>>
│   │   ├── TaskRepository.kt
│   │   └── SyncRepository.kt      # pull sync, mutation replay
│   └── sync/
│       ├── SyncWorker.kt          # WorkManager PeriodicWorkRequest
│       ├── MutationQueue.kt       # Room table: offline mutations pending replay
│       └── ConflictResolver.kt    # conflict detection and resolution logic
├── domain/
│   ├── model/                     # Pure Kotlin domain models
│   ├── usecase/
│   │   ├── SyncUseCase.kt
│   │   ├── ResolveConflictUseCase.kt
│   │   └── CreateEventUseCase.kt
│   └── error/
│       └── ConflictException.kt
└── ui/
    ├── auth/
    │   └── LoginScreen.kt
    ├── calendar/
    │   ├── CalendarScreen.kt      # month/week view
    │   └── EventDetailScreen.kt
    ├── tasks/
    │   └── TaskListScreen.kt
    ├── conflict/
    │   └── ConflictDialog.kt      # same UX as web: side-by-side, server default
    └── shared/
        └── MainViewModel.kt
```

## Auth and Token Storage

```kotlin
// EncryptedSharedPreferences — access token in memory, refresh token persisted encrypted
val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
val prefs = EncryptedSharedPreferences.create(context, "auth_prefs", masterKey, ...)
// Token interceptor: attach access token to every API request header
// On 401: call refresh endpoint, store new tokens, retry original request once
// On refresh failure: clear tokens, navigate to LoginScreen
```

## Room Schema — Key Points

```kotlin
@Entity(tableName = "events")
data class EventEntity(
    @PrimaryKey val id: String,
    val calendarId: String,
    val title: String,
    val startAt: Long,   // epoch millis (UTC)
    val endAt: Long,
    val recurrenceRule: String?,
    val version: Int,    // optimistic locking
    val syncState: SyncState,  // SYNCED | PENDING_CREATE | PENDING_UPDATE | PENDING_DELETE
    val updatedAt: Long,
    val deletedAt: Long?
)
enum class SyncState { SYNCED, PENDING_CREATE, PENDING_UPDATE, PENDING_DELETE }
```

## Offline Mutation Queue

Every user action is first written to Room with `syncState = PENDING_*`, then SyncWorker replays:

```kotlin
// MutationQueue is a Room table:
@Entity
data class PendingMutation(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val entityType: String,   // "event" | "task"
    val entityId: String,
    val operation: String,    // "CREATE" | "UPDATE" | "DELETE"
    val payload: String,      // JSON serialized
    val localVersion: Int,
    val createdAt: Long
)
// Replay order: by createdAt ASC (FIFO)
// On 409 CONFLICT during replay: surface ConflictDialog to user
// On 5xx: exponential backoff, max 5 retries, then flag entity as sync_error
```

## Conflict Resolution (Android)

On receiving 409 from API during sync replay:
1. `ConflictResolver.kt` extracts `your_changes` + `current_server_state` from response.
2. Emit conflict event via StateFlow → observed by active ViewModel.
3. `ConflictDialog.kt` shown if any screen is active; otherwise queued for next foreground.
4. User selects "Keep mine" or "Use server version" — same semantics as web.
5. On "Keep mine": re-PATCH with `version = current_server_state.version`.
6. On "Use server": update Room entity from `current_server_state`, mark SYNCED.

## WorkManager Sync

```kotlin
// Periodic sync: every 15 minutes when CONNECTED (foreground constraint)
// One-off sync: on app foreground, after conflict resolution, after push received
val syncRequest = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
    .build()
// Pull endpoint: GET /sync/changes?updated_after={lastSyncTimestamp}
// Always sync calendars → events → tasks → notifications (ordered by dependency)
```

## ntfy.sh + UnifiedPush

```kotlin
// Add ntfy Android client library
// Each user assigned a unique ntfy topic: "timeleaf-user-{userId}"
// On app start: register UnifiedPush distributor (ntfy preferred, falls back to polling)
// Notification channels: "reminders" (high), "invites" (default)
// No Google Play Services or FCM dependency
// Fallback: in-app notification center always populated from GET /notifications
```

## Phase 3 Acceptance Checklist
- [ ] Login, token refresh, session restoration across app restarts
- [ ] Calendar and task screens show live data from Room (Flow-based)
- [ ] Create event and task while offline; sync on reconnect without data loss
- [ ] Conflict dialog triggered on 409 during sync replay; both resolution paths work
- [ ] Recurring events expanded correctly via lib-recur for current viewport
- [ ] SyncWorker runs every 15 min when network available; manual pull-to-refresh available
- [ ] ntfy push delivers reminder without Google Play Services
- [ ] APK builds and installs via `adb install` or file manager sideload
- [ ] Signed release APK produced by GitHub Actions on main merge

## Invoke These Skills When Needed
- Security review of token storage → `security-review`
- Rollout for APK distribution → `devops-rollout-plan`
