# Android Localization Audit

Scope: first-party Android UI and app-authored messages in English, German, and Spanish. User-authored content, server-provided names/content, third-party UI, and developer diagnostics are excluded.

## Audited Surfaces

| Surface                                                                                      | Result                                                                                                                                        |
| -------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| Calendar month/week/day controls, headers, accessibility descriptions, and month/year picker | Localized; the menu retains selection, selected-state semantics, and dismissal behavior.                                                      |
| Event conflict dialog and event/task editors                                                 | Static labels, recurrence choices, validation, and error states use localized resources.                                                      |
| Keep notes, discussion counts, comments, and reactions                                       | Labels, empty/loading/error states, and singular/plural counts use localized resources.                                                       |
| People management, calendar details, calendar list, invites, and reminder settings           | App-authored labels, accessibility text, validation, and failure feedback use localized resources.                                            |
| Profile, admin, login, registration, setup, and session startup                              | App-authored copy uses localized resources; known API errors map by code, unknown failures use generic localized copy.                        |
| Event detail, collaboration, attachments, task comments, and notifications                   | Visible failures use localized resources; API codes are preserved where available.                                                            |
| Widgets and widget configuration                                                             | App-authored labels and errors use resources; event titles and calendar names remain user/server content.                                     |
| Resource parity                                                                              | English, German, and Spanish have matching keys and format placeholders; each locale defines the plural categories required for its language. |

## Candidate Classification

- Confirmed app-authored English literals in the Compose UI and accessibility scan were moved to English, German, and Spanish resources. The remaining literal matches are the `TimeLeaf` product name and its decorative initial in the login header.
- Resource values identical to English were reviewed. `Server`, `App`, `Version`, `Admin`, `Status`, `URL`, `Countdown`, and cognate labels are shared technical or standard product terms. Language names and date-format examples are intentionally language-neutral. Calendar names, usernames, task/event/memo titles, and formatted `%s` values are dynamic content, not translation copy.
- German membership-role labels were not retained as English: `Owner` and `Editor` now use `Eigentümer` and `Bearbeiter`.
- Known API codes (`UNAUTHORIZED`, `FORBIDDEN`, `RESOURCE_NOT_FOUND`, `VALIDATION_ERROR`, `CONFLICT`, and `RATE_LIMITED`) map to app-owned localized messages. Unknown codes and transport/exception failures use generic localized copy; raw server messages and exception diagnostics are not displayed.
- No confirmed in-scope untranslated app-authored text remains. No audit item was deferred.

## Verification

- Calendar menu labels, accessibility semantics, and month/year picker tests pass.
- API error-code and HTTP-status mapping tests pass, including the unknown-code generic fallback.
- Task-list, invite, registration, and event-delete focused tests pass.
- Full Android design rendering tests and `:app:assembleDebug` are the final gates for this change.
