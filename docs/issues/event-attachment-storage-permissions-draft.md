# Fix event attachment storage permissions for local development

## Draft Status and Destination

Proposed destination: `Pr3st0n007/TimeLeaf` (private, checked on 2026-11-09).
This is a local, uncommitted draft, not a published issue. Publication,
implementation, and closure each require separate explicit user approval.
No additional issue comments are planned; the transcript is included below.

## Privacy Review

The original note retains internal network addresses, event UUIDs, container
hostnames, process IDs, timestamps, and filesystem paths. No redactions have
been applied. Review these details before approving publication, even in a
private repository. Redactions, if requested, must be identified explicitly;
they must not be presented as a verbatim, unredacted transcript.

## Original Note

The user supplied the following note and log verbatim:

```text
erro when uplaoding attachements to event:
"GET","url":"/api/v1/events/6cba7171-bbb5-4bf1-9919-8a02ddaf1f26/attendees","hostname":"10.0.0.23","remoteAddress":"127.0.0.1"},"msg":"incoming request"}
{"level":30,"time":1794252464214,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d4","res":{"statusCode":200},"responseTime":5.931230001151562,"msg":"request completed"}
{"level":30,"time":1794252464241,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d5","req":{"method":"GET","url":"/api/v1/events/cf703762-f8ad-478a-9e38-b4933b67fc80/attendees","hostname":"10.0.0.23","remoteAddress":"127.0.0.1"},"msg":"incoming request"}
{"level":30,"time":1794252464246,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d5","res":{"statusCode":200},"responseTime":4.1393299996852875,"msg":"request completed"}
{"level":30,"time":1794252464276,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d6","req":{"method":"GET","url":"/api/v1/tasks","hostname":"10.0.0.23","remoteAddress":"127.0.0.1"},"msg":"incoming request"}
{"level":30,"time":1794252464284,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d6","res":{"statusCode":200},"responseTime":7.504315998405218,"msg":"request completed"}
{"level":30,"time":1794252469174,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d7","req":{"method":"PATCH","url":"/api/v1/events/ca29fac4-e9d2-4d9a-ba45-e19f6afd4f85?scope=this&occurrence_start=2026-10-29T00%3A00%3A00Z","hostname":"10.0.0.23","remoteAddress":"127.0.0.1"},"msg":"incoming request"}
{"level":30,"time":1794252469194,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d7","res":{"statusCode":200},"responseTime":20.438234999775887,"msg":"request completed"}
{"level":30,"time":1794252469211,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d8","req":{"method":"GET","url":"/api/v1/sync/changes?event_snapshot=true&updated_after=2026-11-09T19%3A27%3A44.274016Z","hostname":"10.0.0.23","remoteAddress":"127.0.0.1"},"msg":"incoming request"}
{"level":30,"time":1794252469218,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d8","res":{"statusCode":200},"responseTime":6.65556900203228,"msg":"request completed"}
{"level":30,"time":1794252469236,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d9","req":{"method":"GET","url":"/api/v1/calendars","hostname":"10.0.0.23","remoteAddress":"127.0.0.1"},"msg":"incoming request"}
{"level":30,"time":1794252469238,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2d9","res":{"statusCode":200},"responseTime":1.869302999228239,"msg":"request completed"}
{"level":30,"time":1794252469277,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2da","req":{"method":"POST","url":"/api/v1/events/ca29fac4-e9d2-4d9a-ba45-e19f6afd4f85/attachments","hostname":"10.0.0.23","remoteAddress":"127.0.0.1"},"msg":"incoming request"}
{"level":50,"time":1794252469287,"pid":4128,"hostname":"ea22097158a3","err":{"type":"Error","message":"EACCES: permission denied, mkdir '/var/lib/timeleaf'","stack":"Error: EACCES: permission denied, mkdir '/var/lib/timeleaf'\n    at async mkdir (node:internal/fs/promises:852:10)\n    at async Object.uploadAttachment (/workspaces/TimeLeaf/packages/backend/src/attachments/attachments.service.ts:158:3)\n    at async Object.<anonymous> (/workspaces/TimeLeaf/packages/backend/src/attachments/attachments.routes.ts:60:28)","errno":-13,"code":"EACCES","syscall":"mkdir","path":"/var/lib/timeleaf"},"msg":"EACCES: permission denied, mkdir '/var/lib/timeleaf'"}
{"level":30,"time":1794252469287,"pid":4128,"hostname":"ea22097158a3","reqId":"req-2da","res":{"statusCode":500},"responseTime":10.668193001300097,"msg":"request completed"}
```

## Problem and Goal

Android event attachment uploads fail with HTTP 500 because the backend cannot
create its configured storage directory. The user reports that PostgreSQL runs
in Docker while the backend runs in a VS Code terminal. Both an image and a PDF
failed. The event remains saved despite the upload failure.

Make the documented local/dev-container development workflow provide persistent,
writable attachment storage without elevated privileges, while preserving
production storage paths and existing attachments. Detect unusable storage at
backend startup instead of waiting for an upload to fail.

## Reproduction and Expected Versus Actual Behavior

Reported steps:

1. Run PostgreSQL in Docker and the backend in a VS Code terminal.
2. Use Android to edit an event and upload an image or PDF.
3. Observe the attachment upload failure; the event remains saved.

Actual: the attachment POST returns HTTP 500, with `EACCES` from recursive
directory creation at `/var/lib/timeleaf`. The preceding event PATCH returns 200.

Expected: an allowed image or PDF within the existing upload size limit uploads
successfully, is listed and downloadable, and remains available after a backend
restart. An unusable configured directory prevents backend startup with a clear
operator-facing error; it does not trigger a silent switch to another directory.

The exact Android error text, image format, file sizes, and precise backend
launch command are unknown. It has not been established whether every possible
file fails or whether the VS Code terminal is inside the dev container. The
failure has not been independently reproduced in this interview session.

## Interview Traceability

- Android client, image/PDF failures, PostgreSQL in Docker, and backend in a VS
  Code terminal: answers A2 and A3.
- Event remains saved: A3 accepts Q7's yes/no subquestion; the final summary
  explicitly repeats this interpretation and is confirmed in A4.
- Persistent local/dev-container storage without elevated privileges,
  preserving production paths and existing files: Q3/A1, then explicit final
  scope confirmation A4.
- Upload, list/download, and persistence after backend restart: final scope
  confirmation A4.
- Unwritable storage prevents startup with an operator-facing error and no
  silent fallback: Q8/A3 and final scope confirmation A4.
- Recurrence behavior and file-policy changes excluded: final scope
  confirmation A4.
- A1 was a broad affirmative answer to mixed questions; it is not
  evidence selecting a launch environment, client, file size, or error text.
  Later specific answers supersede that ambiguity.

## Relevant Code Findings

These are snapshots from the local workspace inspected on 2026-11-09, not
assertions about files currently published on the default branch. The workspace
branch shown by the terminal was `issue-72-settings-refactor`. No remote source
links are asserted for these snapshots.

- `packages/backend/src/config.ts`: `ATTACHMENTS_DIR` defaults to
  `/var/lib/timeleaf/attachments`. Configuration discovers a nearby `.env` or
  `infrastructure/.env` and loads it with dotenv.
- `infrastructure/.env.example`: explicitly sets the same absolute attachment
  directory.
- `README.md`, Development: instructs copying that template, starting PostgreSQL
  and ntfy in Compose, and running the backend locally with
  `pnpm --filter @timeleaf/backend dev`.
- `infrastructure/docker-compose.yml`: the backend service explicitly uses
  `/var/lib/timeleaf/attachments` and mounts `attachments_data` there. That
  service's volume is not automatically storage for a separately launched local
  backend process. Production and Portainer Compose files also reference that
  storage path.
- `packages/backend/src/attachments/attachments.service.ts`, `uploadAttachment`:
  after authorization and file-policy checks, calls recursive `mkdir` before
  reading the upload stream. The provided stack trace points to that call.
  Changing file types does not address the observed directory permission error.
- The service stores relative event-bucketed storage keys in the database;
  absolute paths are resolved against the configured root at runtime. Changing
  the root without preserving existing files can therefore make them inaccessible.
- `packages/backend/tests/integration/attachments.test.ts`: already covers
  upload, list, download, and soft-delete through real backend routes.
- `packages/backend/tests/setup-env.cjs`: supplies a temporary writable
  attachment directory when none is set. That test setup does not exercise the
  documented development storage provisioning path.

Local hypothesis for later verification: the local backend inherited a
container-oriented storage setting without the corresponding writable mount or
directory provisioning. The log proves the permission failure, but the effective
environment and launch context still need verification during developer review.

## Proposed Concept and Scope

1. Give the documented local/dev-container setup an explicit persistent storage
   location writable by the ordinary backend user. Inspect the existing
   dev-container setup before choosing the smallest implementation. Do not rely
   only on changing a default: a copied environment template may override it.
2. Preserve production Compose storage paths and existing data. Respect an
   explicitly configured directory. Do not silently relocate files, select an
   alternate root, or reset storage/database state.
3. Validate attachment storage before the backend begins accepting requests.
   Ensure the directory can be created if absent and can actually store files;
   on failure, stop startup with an actionable operator-facing message. Do not
   expose secrets or internal filesystem details to API clients.
4. Update development setup guidance and relevant provisioning/configuration
   together so a fresh documented setup works without root, sudo, or
   world-writable permissions.
5. Reuse existing attachment tests and add focused setup/startup regression
   coverage at the owning boundary. Verify the Android upload workflow without
   changing client behavior unless a separate user-approved need emerges.

Implementation details remain subject to independent developer review and
approval. No implementation has been authorized by this interview.

## Exclusions and Trade-offs

- No changes to recurring-event attachment ownership or occurrence semantics.
- No changes to MIME rules, extension rules, file size limits, or authorization.
- No object storage migration, automatic attachment migration, broad deployment
  refactor, or unrelated Android UI work.
- Do not solve this by running the backend as root or using `chmod 777`.
- A temporary fallback directory would hide bad configuration and fail the
  persistence requirement; silent fallback is explicitly rejected.
- Failing startup makes all backend endpoints unavailable when attachment storage
  is unusable, rather than only failing uploads. The user accepted this behavior.
- An initial storage check cannot guarantee that disk permissions or capacity
  never change after startup; runtime failures remain a residual operational risk.

## Glossary and ADR Snapshot

The local `GLOSSARY.md` describes Event Participant, Optional Participant, and
Response Status. None is changed by this issue. No new domain term was resolved,
so no glossary change is proposed. "Attachment storage directory" here is an
implementation/configuration term, not a new domain concept.

No applicable ADR was identified or relied on during this interview. No new ADR
is proposed: this is a reversible setup/configuration correction, not a newly
chosen hard-to-reverse architecture. There are no glossary/ADR requirement
excerpts to publish for this issue.

## Assumptions and Remaining Unknowns

- The exact effective `ATTACHMENTS_DIR`, launch command, runtime user, and
  development environment must be checked during developer review. Do not infer
  them solely from the absolute path or container-like hostname in the log.
- Exact image format, image/PDF sizes, and Android error wording are unknown.
  Use valid fixtures within the existing file-policy limits for regression tests.
- Existing development storage contents and ownership have not been inventoried.
  Preserve them; any required migration or material scope change needs a decision.
- No claim is made that production uploads are broken. Preserve production
  configuration and verify compatibility rather than assuming it needs repair.

## Test Plan and Acceptance Criteria

- [ ] Following the updated documented local/dev-container setup as an ordinary
  user yields writable, persistent attachment storage without elevated
  privileges or world-writable permissions.
- [ ] An authorized Android user can upload an allowed image and a PDF within
  the current size limit; each POST returns 201, appears in the attachment list,
  and downloads with the same bytes.
- [ ] After a backend restart using the same configuration, both uploaded files
  remain listed and downloadable with unchanged contents.
- [ ] Existing attachments remain accessible; production storage paths and
  volume mappings are preserved. No silent storage-root switch occurs.
- [ ] An explicitly configured writable directory is honored. An absent but
  creatable directory is prepared successfully before serving requests.
- [ ] An uncreatable or unwritable configured directory prevents backend startup
  before requests are accepted, with a clear operator-facing diagnostic.
- [ ] Regression coverage catches the development setup/configuration mismatch,
  rather than testing only a separately supplied writable temporary directory.
- [ ] Existing attachment lifecycle and policy tests pass unchanged in behavior.
- [ ] Development setup and persistent storage instructions match the
  implementation; no reset, deletion, or automatic migration is required.

Suggested verification: focused storage configuration/startup checks and the
existing backend attachment integration suite, followed by the Android image/PDF
workflow and a backend restart. Test unusable directories under an unprivileged
user or a deterministic permission-failure fixture; a root-run permission test
must not produce false confidence. Run relevant compile/lint gates for whatever
files are ultimately touched. No tests or implementation gates were run during
this interview-only phase.

## Available Interview Transcript

This contains all visible interview questions, user answers, corrections, and
scope confirmation in order. The original note and log are preserved separately
above. Tool output and non-question progress updates are not interview turns.
No missing answers have been invented. A1's ambiguity is retained.

<details>
<summary>Complete available interview questions and answers</summary>

### Assistant - Round 1

The log identifies the immediate failure: the upload returns HTTP 500 because the backend cannot create `/var/lib/timeleaf`. It fails before reading the attachment contents.

The development instructions copy an environment template that selects `/var/lib/timeleaf/attachments`, then run the backend locally. Compose mounts a storage volume at that path, but the documented local setup does not provision it. Existing attachment tests use a temporary writable directory, so they bypass this setup problem. See [configuration](packages/backend/src/config.ts#L54) and [upload code](packages/backend/src/attachments/attachments.service.ts#L158).

This establishes a configuration mismatch worth investigating, but not yet which launch setup produced your log. No files have been changed.

**Q1 - Failing Environment:** Was this backend running through `pnpm ... dev` inside the VS Code dev container, directly on the host, or as the Compose backend service? Which client were you using: Android or web?

**Q2 - Reproduction and Impact:** What file type and approximate size did you upload? Does every upload fail? After the error, does the event remain saved, and what message does the client show?

**Q3 - Proposed Scope:** Should this issue ensure that the documented local/dev-container setup supports persistent attachment uploads without elevated privileges, while preserving production storage paths and existing attachments?

Recommended: **yes**, with verification covering upload, download, and availability after a backend restart. Treat recurring-event attachment behavior and file-policy changes as out of scope unless you have observed separate failures there.

I’ll use your answers to refine the acceptance criteria before drafting an issue. Nothing will be published without your approval.

### User - A1

```text
yes to all
```

### Assistant - Round 2

Scope confirmed: persistent uploads in local/dev-container development without elevated privileges, preserving production paths and existing attachments. Verification will cover upload, download, and persistence after a backend restart.

Two factual questions still need specific answers:

**Q4 - Environment:** Was the backend running inside the VS Code dev container, directly on the host, or as a Compose service? Were you uploading from Android or web?

**Q5 - Reproduction:** What file type and approximate size failed? Do all uploads fail, does the event remain saved, and what error does the client display?

**Q6 - Storage Failure:** If the configured storage directory is unwritable, should the backend refuse to start with a clear operator-facing error rather than accepting requests that later fail?

Recommended: **yes**, without silently switching storage directories, which could make existing attachments appear missing.

### User - A2

```text
postgres is running as docker. backend in vs code terminal

it was an image and pdf - both thro an error
```

### Assistant - Round 3

Confirmed: PostgreSQL runs in Docker, the backend runs in a VS Code terminal, and both an image and a PDF fail to upload. That is consistent with the logged storage permission failure.

**Q7 - Client and Impact:** Were you using Android or web? Does the event remain saved after the upload fails, and what error appears in the app? Approximate file sizes are helpful if known.

**Q8 - Startup Behavior:** Should an unwritable attachment directory prevent backend startup with a clear operator-facing error, without silently switching directories?

Recommended: **yes**. This detects the configuration problem before users attempt uploads and avoids making existing attachments appear missing.

The proposed scope remains a persistent, writable directory for local development without elevated privileges, preserving production storage and existing files. After these answers, I’ll summarize the agreed behavior for your confirmation before drafting the issue.

### User - A3

```text
android and yes to all
```

### Assistant - Final Scope Confirmation

Confirmed: you used Android, both image and PDF uploads fail, and the event remains saved. You also approve failing backend startup with a clear error if attachment storage is unwritable, without silently changing directories.

**Agreed Scope**
- Make the documented local/dev-container setup support persistent attachment storage without elevated privileges.
- Preserve production storage paths and existing attachments.
- Verify image and PDF upload, list/download, and availability after a backend restart.
- Verify that unwritable storage prevents startup with an actionable operator-facing error.
- Exclude recurrence behavior and file-policy changes.

The exact Android error text and file sizes remain unspecified; I’ll mark them as unknown rather than infer them. The backend log establishes HTTP 500 with `EACCES` during directory creation.

Does this accurately capture our shared understanding so I can draft the issue? This approval would authorize drafting only, not publication or implementation.

### User - A4

```text
yes
```

</details>