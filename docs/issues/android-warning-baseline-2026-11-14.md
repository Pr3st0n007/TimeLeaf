# Android Warning Baseline — 2026-11-14

This is the baseline requested by [issue #89](https://github.com/Pr3st0n007/TimeLeaf/issues/89). It records what could be verified in this environment; it does not mark historical IDE findings stale or intentional.

## Eighth refreshed IDE export

The supplied export contains **1,173 findings**: aggregate `.xml` 728,
`unused` 433, `UnusedSymbol` 10, and two toolchain version advisories.
Profile metadata is separate; the export does not identify a Git revision.

- **#104:** `PushRegistration.currentDistributor` is absent after its
  removal; the other reported `UnusedSymbol` findings remain. The avatar
  module and its sole binding are consumed by the generated debug Hilt
  component, which provides `LocalAvatarStore` to the binding. A scoped
  `unused` suppression was added to this one module, not the inspection
  category. Debug assembly, all 12 `ProfileViewModelTest` tests, and main/test
  lint pass. A fresh IDE inspection is necessary to verify whether the
  suppression addresses both reported IDE findings. The previously
  documented disconnected feature paths and result-field decisions remain.
- **#102 and #107:** ThreadConstraint is enabled without a supplied result
  file. Lint still reports the two toolchain version advisories. The existing
  compiler deprecation, remote-CI, release and device coverage limitations
  remain; a zero-warning result is not claimed.

## Seventh refreshed IDE export

The supplied export contains **1,174 findings**: aggregate `.xml` 728,
`unused` 433, `UnusedSymbol` 11, and two toolchain version advisories.
Profile metadata is separate; the export does not identify a Git revision.

- **#104:** The earlier removed declarations no longer appear. The only new
  `UnusedSymbol` is `PushRegistration.currentDistributor`, left without a
  caller after the push ViewModel was removed. It has now been removed;
  active registration still obtains the distributor through its bridge.
  The reported avatar binding is a Hilt module and remains registered in
  the generated debug component. Eight deferred candidates and nine
  unresolved records from the previous review remain; a post-change IDE
  export is needed for the new push cleanup.
- **#106:** Spelling, grammar and style remain enabled with no supplied
  result files. This is a second clean export for those inspections, within
  the scope actually inspected.
- **#102 and #107:** ThreadConstraint is enabled without a supplied result
  file. The two build-tool advisories remain. On 2026-11-15, Kotlin's
  [compatibility table](https://kotlinlang.org/docs/gradle-configure-project.html)
  still lists Gradle 9.7.0 and AGP 9.3.1 as the fully supported maxima for
  KGP 2.4.20–2.4.21; newer versions are possible but not fully supported.

Debug assembly, main/test lint, and all seven `PushRegistrationTest` tests
pass after the push cleanup. Lint still reports the two version advisories.
The full 585-test run recorded below preceded this latest change.

## Sixth refreshed IDE export

The supplied export contains **1,187 findings**: aggregate `.xml` 730,
`unused` 433, `UnusedSymbol` 22, and two toolchain version advisories.
Profile metadata is separate. The export does not identify a Git revision.

- **#106:** Spelling, grammar and style are enabled and have no supplied
  result files. This supports the disappearance of the prior findings in
  this inspection, including after the dictionary update.
- **#104:** Compared with the previous per-record review, the only new
  aggregate finding is the JUnit `AppLanguageTest` test method, which is
  retained as a test entry point. The seven previously removed historical
  migrations remain absent. After this export, the uncalled private
  `CommentsSection` was removed; the active event-detail comment list,
  loading, editing, deletion and reactions remain in place. The debug build,
  eight selected comment tests and main/test lint pass. A fresh IDE export
  is needed to verify the removal. The user subsequently approved removing
  uncalled feature code after verification. Legacy event and memo repository
  methods, an unused calendar queue wrapper, an unused member-role wrapper,
  an unused sync use case, and an unrequested push status ViewModel were
  removed. The unused event-data Hilt entry point and widget task accessor
  were also removed; active API methods, widget dependencies, queue flushes,
  and staged member-role updates remain. Eight deferred candidates and nine
  unresolved records remain for review, including the disconnected device
  calendar and conflict flows. A post-cleanup inspection is still required.
  Final debug assembly, all **585 tests in 61 suites**, and main/test lint
  pass. Lint reports the two version advisories, and recompilation still
  reports the previously documented Security and widget API deprecations.
- **#102 and #107:** No ThreadConstraint result was supplied with that
  inspection enabled. Lint still reports two toolchain advisories; prior
  remote-CI, release and device coverage limitations remain.

## Fifth refreshed IDE export (after migration cleanup)

The supplied export contains **1,204 findings**: aggregate `.xml` 729,
`unused` 433, `UnusedSymbol` 22, spelling 13, grammar 3, style 2, and
toolchain version advisories 2. Profile metadata is separate. The export
does not identify the inspected Git revision.

- **#104:** Compared with the prior per-record review, the aggregate and
  `unused` signatures are unchanged; `UnusedSymbol` has exactly the seven
  removed historical migrations absent and no new signatures. The 18
  deferred candidates and 12 unresolved records remain.
- **#106:** Spelling fell from 238 to 13 results, consistent with the custom
  dictionary being loaded. English weekday and name fixtures were added to
  the dictionary; the four reported Unicode escapes were replaced with the
  equivalent pin character. German and Spanish wording was adjusted for the
  reported grammar and style findings, preserving the format arguments.
  Debug assembly, main/test lint and 19 selected localization/calendar
  tests pass; lint reports the same two version advisories. Another IDE run
  is needed to verify these changes and dictionary reload.
- **#102 and #107:** The two toolchain advisories remain; no ThreadConstraint
  result was supplied. The previous toolchain, CI, release and device
  limitations remain. This export does not by itself establish a clean IDE
  run or a zero-warning build.

## Fourth refreshed IDE export (after screenshot thread fix)

The supplied export contains **1,431 findings**: aggregate `.xml` 729,
`unused` 433, `UnusedSymbol` 29, spelling 238, and toolchain version
advisories 2. Profile metadata is separate. The export does not identify a
Git revision, but the 42 shifted widget-test finding locations match the
source changes in `e5c823a`.

- **#102:** No `AndroidLintThreadConstraint` result was supplied, although
  that inspection is enabled in the exported profile. This supports the
  disappearance of the prior screenshot-thread finding in this inspection;
  it does not establish zero Gradle lint warnings. The two toolchain version
  advisories remain.
- **#104:** Both `unused` and `UnusedSymbol` files are byte-identical to the
  third export. The aggregate has the same 729 path, entry-point, description
  and highlighted-element signatures; only widget-test line locations
  changed. After this export, the user confirmed that local data may be reset
  during upgrades. The seven unregistered and unreferenced migrations for
  1→2 through 5→6, 9→10 and 12→13 were removed. The existing database
  builder and its destructive fallback were not changed. Where no complete
  registered migration path exists, that fallback can erase local data,
  including unsynced changes; it was already configured before this removal.
  The remaining 18 deferred candidates and 12 unresolved records still need
  their documented decisions. The debug build, four existing event/task
  migration tests, and main/test lint pass after removal; lint still reports
  the two version advisories. A post-removal IDE export is needed.
- **#106:** All 238 spelling findings are still covered by `TimeLeaf.dic`:
  66 occur in the dictionary file itself and 172 elsewhere. Dictionary
  registration in the inspecting Studio process is still not verified.
  Grammar and style are enabled and have no supplied result files.
- **#107:** This is IDE evidence, not a new build, remote CI run, release
  shrink or device test. The previously documented warning and coverage
  blockers remain; no ticket is claimed complete.

## Third refreshed IDE export (after `bbf0295`)

The next user-supplied run on 2026-11-14 contains **1,432 records** in six
result files: main 321, tests 1,037, other 74; **1,430** exact
path/line/description/severity signatures. The seventh file is profile
metadata. Counts include the aggregate `.xml` exactly once.

| Report | Records |
|---|---:|
| Aggregate `.xml` | 729 |
| `unused` | 433 |
| `UnusedSymbol` | 29 |
| `AndroidLintAndroidGradlePluginVersion` | 2 |
| `AndroidLintThreadConstraint` | 1 |
| `SpellCheckingInspection` | 238 |

The metadata still identifies plugin build `262.10968.63.2622.16840690`.
Thread constraints, spelling, Grazie grammar/style, unstable API usage, and
unused inspections remain enabled. The absence of unstable-API results
verifies the previous narrow Gradle DSL dispositions in this IDE run.
The exact inspected revision, product version and generated-source scope are
still not encoded. This inventory does not imply a clean IDE run.

### Issue #102: screenshot encoding thread boundary

The new error is in `MonthWidgetRenderingTest.render`: view creation/drawing
requires the UI thread, whereas PNG compression must run on a worker thread.
The helper now performs directory creation and file encoding inside
`runBlocking(Dispatchers.IO)`, after drawing finishes. Completion is awaited
before returning the view, preserving screenshot determinism. Directory
creation and `Bitmap.compress` success are explicitly asserted instead of
silently discarding their Boolean results. No thread-check suppression was
added and no production widget behavior changed.

All **39 widget rendering tests** pass; main/test lint passes with zero errors
and only the two previously documented toolchain-version advisories.
The generated screenshot PNG signatures and dimensions were also checked.
A post-change IDE rerun is still needed to verify its inference result;
Gradle lint is not represented as an IDE rerun.

### Issue #104: third unused-code reconciliation

The **1,191** current unused records reconcile to 1,184 matches and seven
new records. All **17** removals from the previous pass are absent. The
seven new findings are six JUnit entry points and one generated Hilt
interface contract, all verified and retained.

Current dispositions: **895 framework/dynamic contracts**, **259 actual
references/interface contracts**, **18 deferred dead-code candidates** and
**19 unresolved records**. The seven historical migrations remain explicitly
preserved for unknown deployed-schema compatibility, not falsely described
as dynamically used. The existing dormant-feature/public-contract and
unverified-consumer decisions remain open.

No new safe removal surfaced, so this pass makes no additional production
changes for #104. Repeatedly deleting or suppressing the same unresolved
contracts would not provide the required evidence. The per-record session
review was refreshed; #104 stays open rather than claiming all 1,191
records are cleared.

### Issue #106: dictionary registration is still unverified

Of the **238** spelling records, **66** now point into `TimeLeaf.dic` itself;
the other **172** are the same technical/fixture/wrapper vocabulary accounted
for in the previous pass. Every token remains covered by the existing
68-word custom dictionary after case normalization. There is no newly
misspelled user-facing text to correct. Grammar/style checks are still
enabled and have no result files.

The export therefore does **not** establish that the inspection process
loaded the custom dictionary; adding the file to the project alone is not
registration. It also cannot distinguish an unregistered path from stale
IDE state. The dictionary is deliberately unchanged instead of moving it
again or suppressing all spelling checks.

Before the next run, open **Settings > Editor > Natural Languages >
Spelling > Custom dictionaries**, add/select the existing `TimeLeaf.dic`,
and apply the settings in the same Android Studio project/process used for
Inspect Code. Check that `byday` is accepted in the existing recurrence
source, then rerun the complete inspection/export. If it is still flagged,
capture the dictionary settings and Studio product/build plus its dictionary
loading error from the IDE log; the XML report alone lacks that diagnostic.
No personal IDE workspace or logs are available here. #106 remains open
on this concrete external verification prerequisite.

### Issue #107: third-pass gate verification

The final full command
`./android/gradlew -p android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain`
passes in **4m 25s**: **583 tests across 61 suites**, zero
failures/errors/skips. The earlier focused invocation reran unit-test Kotlin
compilation and lint analysis after the thread fix. The full invocation
reran all tests; build/lint outputs were otherwise mostly up to date.

The committed CI guard passes the final XML report with **two retained
advisories and zero unexpected findings**. This verifies the lint gate
locally, not a remote CI execution or another IDE run.

The [official Kotlin compatibility table](https://kotlinlang.org/docs/gradle-configure-project.html)
was rechecked for this pass on 2026-11-14: KGP 2.4.20–2.4.21 still lists
Gradle 9.7.0 / AGP 9.3.1 as fully supported maxima. The supplied IDE report
recommends Gradle 9.9.0; current CLI lint recommends 9.9.1. Both recommend
AGP 9.5.1 / 9.3.3. Neither recommendation was hidden or adopted outside the
selected fully supported tuple just to reach zero.

#102 and #107 stay open on zero-warning acceptance; #104's 37 remaining
decisions and #106's dictionary-loading verification also remain open.
Previously recorded compiler/manifest warnings and signed-release/device
coverage gaps are not cleared by an up-to-date build. All four tickets retain
their in-progress state with these concrete prerequisites.

## Second refreshed IDE export (after `7394ddb`)

The user supplied another Android Studio export on 2026-11-14 after the
first cleanup pass. Its seven result files contain **1,381 records**:
main 335, tests 1,033, other 13; 1,379 exact
path/line/description/severity signatures. The eighth XML file is profile
metadata, not a result file.

| Report | Records |
|---|---:|
| Aggregate `.xml` | 723 |
| `unused` | 442 |
| `UnusedSymbol` | 36 |
| `AndroidLintAndroidGradlePluginVersion` | 2 |
| `RemoveRedundantQualifierName` | 1 |
| `SpellCheckingInspection` | 172 |
| `UnstableApiUsage` | 5 |

The metadata still names `Project Default` and plugin build
`262.10968.63.2622.16840690`. Spelling, Grazie grammar/style, redundant
qualifiers, unstable API use, and unused-symbol inspections are enabled.
Absent result files therefore support the disappearance of the first pass's
grammar/style and other Kotlin findings; they do not imply disabled checks.
Exact inspected revision, product version, and generated-source inclusion
remain unrecorded.

### Issue #104: second unused-code reconciliation

All **1,201** unused records were reconciled: 1,195 match the earlier review,
and six are new. Eleven previously resolved findings are absent. Current
dispositions are 1,147 verified references/contracts, **17 newly resolved
removals**, 18 deferred candidates, and 19 unresolved records.

The safe cleanup removes ignored conflict/push/navigation parameters and
updates their callers, removes no-caller widget/sync helpers and a private
exception payload, and drops two no-op rendering-helper dimension parameters.
Push instance-ID initialization, optimistic locking, widget keys/cleanup,
Hilt interfaces, viewport qualifiers, and test assertions are preserved.

The targeted debug assembly/compilation check passed **272 tests across
14 suites**, with zero failures/errors/skips. Final full-tree validation also
passes, as recorded below. Counts describe the supplied report, not a
regenerated post-fix inspection.

Remaining decisions include seven historical migrations whose deployed-schema
compatibility is unknown, dormant feature/public contracts, unverified Hilt
consumers, and result payload fields. These were not deleted or globally
suppressed merely to clear the IDE. #104 remains open for those decisions and
post-change inspection.

### Issue #105: single remaining qualifier

The only current finding in the ticket's Kotlin categories is
`mockk<android.content.Context>()` in `eventLinksLaunchBrowserWithoutValidation`.
It now uses the existing `Context` import. No behavior or assertion changed.
This second export verifies the previous cleanup, with that one concrete
follow-on correction. Main/test Kotlin compilation and the focused
`DesignRenderingTest.eventLinksLaunchBrowserWithoutValidation` test pass.
No third IDE run is claimed.

### Issue #106: explicit shared dictionary registration

The new run has no Grazie grammar/style results with both checks still
enabled, but spelling reports 172 entries, including words already present
in the former project-state XML dictionary. Mere token coverage did not
prove Android Studio loaded that dictionary. The cause of that IDE loading
failure cannot be established without its local settings/logs.

The word list is now the explicitly supported plain-text custom dictionary
[`android/TimeLeaf.dic`](../../android/TimeLeaf.dic), with one accepted word
per line. It replaces the implicit project-state XML rather than maintaining
two divergent lists. Five additional German/Spanish attachment-fixture words
are accepted: Keine, Dateien, angehängt, archivos, adjuntos. All 172 entries
are technical identifiers, intentional fixture text, or generated wrapper
tokens; user-facing translations and `gradlew.bat` are unchanged.

**Required Android Studio step:** in **Settings > Editor > Natural Languages >
Spelling**, add the checked-in `android/TimeLeaf.dic` to **Custom dictionaries**.
When opening `android/` as the project, select `TimeLeaf.dic` in that root.
Confirm it is selected, then rerun Spelling, Grazie grammar and Grazie style
on main, tests, Gradle files, and the wrapper.

Custom dictionary paths are stored in IDE workspace state, not a shareable
`spellchecker.xml` project component. No fabricated configuration file or
committed personal workspace was added. These steps follow
[JetBrains' spellchecking documentation](https://www.jetbrains.com/help/idea/spellchecking.html#configure-dictionaries)
and the checked
[SpellCheckerSettings storage implementation](https://github.com/JetBrains/intellij-community/blob/master/spellchecker/src/com/intellij/spellchecker/settings/SpellCheckerSettings.java).
#106 stays open until the registered dictionary is verified by an IDE run.

### Issues #102 and #107: current build-tool dispositions

The five `UnstableApiUsage` findings concern two required DSL expressions:
AGP's language-split configuration and Gradle's centralized repository policy.
Each expression now has its own explained suppression; the inspection remains
enabled everywhere else. Language splits must stay disabled for packaged
locale switching (#103), and `FAIL_ON_PROJECT_REPOS` must continue rejecting
project-specific repository additions. Removing either API to silence the
IDE would change the intended build behavior.

Gradle 9.7.0 explicitly
[documents centralized repository declarations as incubating](https://docs.gradle.org/9.7.0/userguide/centralizing_repositories.html).
Recheck both narrow dispositions when upgrading the selected toolchain; remove
them when these APIs no longer carry `@Incubating`. A post-change IDE pass is
still needed to confirm suppression recognition in Kotlin Gradle scripts.

The official Kotlin compatibility table was rechecked again for this export:
KGP 2.4.20–2.4.21 still has fully supported maxima of Gradle 9.7.0 and AGP
9.3.1. The two newer-version advisories are real recommendations, not false
positives. They are not suppressed to manufacture a zero-warning result.
#102 and #107 therefore cannot yet be closed on their zero-warning criteria.

CI now checks the XML lint report after building/linting/testing. It retains
at most one advisory at each exact Gradle/AGP pin location, only with
`AndroidGradlePluginVersion`, Warning severity, and a message naming the
reviewed current version. Any other finding, duplicate advisory, moved
location, or changed pin causes failure. Missing/malformed reports also fail.
The two recommendations stay visible in reports and CI output: this is a
**no-new-findings guard**, not a zero-warning gate or a lint baseline.
Remove the two explicit allowances once a fully supported newer tuple is
adopted; changes require another compatibility review.

The exact workflow guard was exercised against the real report, an empty
clean report, a new warning, a duplicate advisory, a changed pin, a different
location, an error at a pin, and invalid/missing/malformed reports. All outcomes
matched the intended pass/fail policy. Workflow YAML and full-SHA action pins
were validated; both Gradle scripts compile via `./gradlew help`.
These are local checks, not a claimed remote GitHub Actions run.

The shared `Project Default` profile was moved from the repository-root
`.idea` into `android/.idea/inspectionProfiles`, matching the Android Studio
project root identified by this export. Existing preview checks are preserved;
the seven currently reported/verified categories above are explicitly enabled.
This does not assert coverage of every IDE default, so the release check must
use the complete enabled profile, not only these seven inspections.

**Manual release inspection checklist:**

1. Open `android/`, select its checked-in **Project Default** profile, and
   register `TimeLeaf.dic` as described above.
2. Run **Analyze > Inspect Code** on the entire project with test sources
   included. Record the Studio product/build, Git revision, effective profile,
   scope, and whether generated sources were included. Keep generated findings
   separate from editable sources; do not edit generated code.
3. Replace the local export as a complete set, including the aggregate `.xml`
   and `.descriptions.xml`, so obsolete result files cannot contaminate counts.
4. Account for every result record, including aggregate unused findings and
   justified framework entry points; do not interpret an absent category as
   clean without checking its enabled state.
5. Run the full debug build, main/test lint and unit tests; archive the XML/HTML
   reports. Run signed-release shrinking and real-device locale/widget/sync
   checks when their prerequisites are available; otherwise record the gap.

### Final second-pass validation

`./android/gradlew -p android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain`
passed in **7m 15s**, with 62 of 64 tasks executed. XML totals are **583 tests
across 61 suites**, zero failures/errors/skips. Main/test lint reports **zero
errors and two toolchain-version warnings**. The committed CI lint guard also
passes against that final report: two retained advisories, zero unexpected
findings. The IDE export itself was not regenerated by these Gradle checks.

Unlike the prior mostly up-to-date build, this compilation also exposes
pre-existing compiler deprecations: nine Jetpack Security API warnings in
`SessionStore` and two legacy widget-collection API warnings in
`MonthCalendarWidget`. The unit-test manifest merge warns about a
WorkManager initializer removal marker with no matching declaration; JVM
class-sharing and native-library stripping notices also appear. These are
not in the lint XML and are not covered by the lint-only CI guard. They were
not globally suppressed or hidden. Zero **build** warnings cannot be claimed;
storage/widget API migration and manifest behavior require their own verified
compatibility work rather than an unused-code cleanup.

### Issue #102: test-source coverage reverified

The second export includes test modules and explicitly enables
`AndroidLintThreadConstraint`, `AndroidLintWrongConstant`,
`AndroidLintRememberInComposition`, and `AndroidLintRestrictedApi`.
None has a result in this run. Gradle still uses `checkTestSources = true`
and `ignoreTestSources = false`; the final invocation executed both main and
unit-test lint analysis and passed all 583 unit tests.

The first three implementation criteria are verified, but the combined
main/test lint result still contains the two build-configuration advisories.
Its required zero-warning result is therefore not met. #102 remains open,
with the compatibility recheck and remaining action recorded above.

## Refreshed IDE export supplied on 2026-11-14

The user supplied a new Android Studio run after revision `298f4ca`.
The 24 result XML files now contain **1,469 records**: main 403, tests 1,053,
other 13. Exact path/line/description/severity deduplication leaves 1,462
signatures; this is not semantic deduplication. The aggregate `.xml` contributes
719 records, and `unused.xml` contributes 442. Both are included once.

The profile metadata names `Project Default` and plugin build
`262.10968.63.2622.16840690`. The export includes main and test modules.
The Android Studio product version, exact inspected revision and
generated-source inclusion are not encoded in the result files.

| Report | Records |
|---|---:|
| Aggregate `.xml` | 719 |
| `unused` | 442 |
| `UnusedSymbol` / `UnusedVariable` | 44 / 1 |
| `AndroidLintAndroidGradlePluginVersion` / `AndroidLintAppBundleLocaleChanges` | 2 / 1 |
| `CanBeParameter` / `DestructuringDeclaration` / `IntroduceWhenSubject` | 1 / 6 / 1 |
| `KotlinUnusedImport` / `MoveLambdaOutsideParentheses` / `RedundantIf` | 13 / 1 / 1 |
| `RedundantSuppression` / `RemoveExplicitTypeArguments` / `RemoveRedundantQualifierName` | 1 / 10 / 28 |
| `ReplaceIsEmptyWithIfEmpty` / `SameReturnValue` / `UnnecessaryVariable` | 1 / 3 / 3 |
| `UsePropertyAccessSyntax` / `VariableInitializerIsRedundant` / `UnstableApiUsage` | 3 / 1 / 5 |
| `SpellCheckingInspection` / `GrazieInspection` / `GrazieStyle` | 167 / 5 / 10 |

This inventory supersedes the earlier "historical export only" blocker:
current locations can now be investigated. It is an input to cleanup, not a
claim that all findings are resolved.

### Issue #103: confirmed IDE locale false positive

The fresh IDE locale warning still targets `AppLanguage.wrap`. Decoding
`BundleConfig.pb` in the generated debug AAB using the cached bundletool and
protobuf classes shows `split_dimension { value: LANGUAGE negate: true }`.
Language splits really are disabled, so Play Core language downloads are
unnecessary. A method-local `AppBundleLocaleChanges` suppression records this
verified false positive; no category-wide lint disable was added.

The related setter inspection is also a false positive with the selected SDK:
`config.locales = ...` fails Kotlin compilation with `VAL_REASSIGNMENT`.
The working `setLocales` call is retained with a method-local
`UsePropertyAccessSyntax` suppression.

Two Robolectric cases (API 32 and 33) switch German, Spanish and English and
resolve packaged translations without downloads. Both pass, as do
`:app:assembleDebug` and `:app:lintDebug`. Resource/test fixtures and the
production Compose changes from the earlier #103 work are unchanged.
Physical-device and signed-release checks remain unexecuted.

### Issue #104: reviewed unused-declaration findings

All 1,206 records across `.xml`, `unused.xml`, `UnusedSymbol.xml`, and
`UnusedVariable.xml` received a per-record classification. Of these, 884 have
verified dynamic/framework references and 259 have actual references or
interface-contract uses. Retrofit parameters, Hilt accessors, manifest entry
points, Room contracts, and test entry points were preserved.

Eleven safe removals cover unused error-reset methods, settings-only helpers
and color state, three Compose remember wrappers, widget constants and an
unused enum property, plus an unused test binding whose initializer still
executes. Enum names and task-inclusion behavior remain unchanged.

The review still has 31 dead-code candidates and 21 unresolved records.
These include dormant device-calendar/conflict UI, unregistered historical
migrations, DI-only ViewModels, and result payload fields. Their removal is
not approved merely by an IDE warning. #104 remains open for these decisions
and a post-change IDE inspection; no complete clearance is claimed.

The targeted removal check passed 270 tests across 13 suites. The final
combined debug assembly, full unit-test and lint invocation passed in 4m 58s:
**578 tests across 60 suites, zero failures/errors/skips; lint has zero errors
and two toolchain-version warnings**. Release shrinking and physical-device
checks were not executed.

### Issue #106: refreshed spelling and grammar cleanup

All five grammar and ten American-English style records were reviewed.
Natural-language comments now use color/canceled/modeled/center, the setup
message uses "afterward", and the ambiguous cursor/height/save wording was
clarified. API status strings such as `"cancelled"` remain unchanged.

All 167 spelling records are valid technical tokens, language fixtures, or
generated-wrapper fragments, not misspelled user-facing English.
Examples include RFC recurrence keys, `REMOTEVIEWS`, `SPDX`, Unicode surrogate
fragments, German/Spanish test text, and `"berly"` appended to `"Kim"` in the
rename test. No generated wrapper was edited.

The dictionary previously lived at repository-root `.idea`, but this export
identifies `$PROJECT_DIR$/app`, i.e. the Android project rooted at `android/`.
The dictionary is now located in `android/.idea/dictionaries/TimeLeaf.xml`
and includes the verified fixture/technical tokens. A case-insensitive audit
finds no uncovered token in the supplied spelling report. Inspection
categories remain enabled. Locale and settings-flow tests and lint pass.
Android Studio must reload this project dictionary and rerun the three
inspections before claiming a clean post-change IDE report; #106 remains open
until that validation.

### Issue #105: refreshed Kotlin inspection cleanup

The refreshed locations are now actionable. Removed the 13 reported unused
imports (including a duplicate test import), unnecessary constructor storage,
inferable type arguments, redundant qualifications, an obsolete suppression,
temporary aliases, and the redundant Boolean branch. Recurrence fast-forward
dispatch now uses a `when` subject with Kotlin guards, preserving the original
branch order and predicates. The reminder immutable flag is used directly;
the biometric timeout remains an overridable property.

Simple field-only loops use destructuring. Two positional destructuring hints
in `MutationQueue` are intentionally retained with loop-local explanations:
the task predicate uses widely separated database fields, and the notification
loop needs only id/readAt. Named field access avoids coupling these predicates
to positional column order. The SSE JSON helper is a named fixture retained
with a method-local explanation. The locale setter suggestions in production
and the locale test are suppressed narrowly because the suggested property
assignment does not compile with the selected SDK, as verified above.

No inspection category was globally disabled. The final-tree command
`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain`
passed, including main/test Kotlin compilation and all 578 tests. A fresh
post-change Android Studio export is still needed to verify these local
dispositions and detect any follow-on IDE suggestions; #105 remains open.

### Issues #100, #102 and #107: compatibility recheck

The official Kotlin compatibility table was fetched again on 2026-11-14
during this refreshed-export pass. KGP 2.4.20–2.4.21 still lists fully
supported maxima of Gradle 9.7.0 and AGP 9.3.1. Thus newer-version suggestions
do not change the selected compatible versions. Final lint suggests Gradle
9.9.1 and AGP 9.5.1 (or 9.3.3) and reports **zero errors, two warnings**.
#100 remains complete; #102 and #107 remain blocked on their zero-warning
criteria. No unsupported upgrade or global lint disable was introduced.
`warningsAsErrors` remains false rather than enabling a known-failing gate.
The refreshed inventory also still requires a post-fix IDE run before the
complete inspection gate can be certified.

## Scope and traceability

- Baseline revision: `c76c2d99e79a2253f89671afb3b26a085259e1aa`.
- Baseline branch: `create-first-release`.
- Scope source: the text of issue #89 and the local `problems/` export. The issue has no comments, and its original note and interview transcript were not available. The user authorized proceeding on these available sources on 2026-11-14; no transcript-based verification is claimed.
- The export is local and `problems/` is gitignored. Its capture date and Inspect Code scope are not recorded in the available files, so it cannot be established as a dated or complete historical IDE run.
- The export metadata names the profile `Project Default`; the repository contains `.idea/inspectionProfiles/Project_Default.xml`. The available profile file has explicit Compose/Glance preview inspection settings, but does not establish the full effective IDE defaults or whether this profile was active during a fresh run.
- The export metadata contains inspection/plugin build identifiers `262.10968.63` and `262.10968.63.2622.16840690`; an Android Studio product version could not be verified.
- The recorded paths contain `src/main`, `src/test`, and other project paths. No generated-source path was found in the records, but whether generated files were included by Inspect Code is unknown.

## Environment and initial baseline run

| Item | Result |
|---|---|
| Host | Linux x86_64 under WSL2 |
| Java | Temurin OpenJDK 17.0.20 |
| Gradle wrapper | Gradle 9.7.0 |
| Android Gradle Plugin / lint | 9.5.1 |
| Project Kotlin plugin | 2.4.10 |
| Android compile SDK | 37 |
| Android Studio | Not installed or available on `PATH` or in the checked install locations; a fresh Inspect Code pass could not be run |

The requested command `./android/gradlew -p android :app:lintDebug :app:testDebugUnitTest --console=plain` succeeded. Because the first lint analysis tasks were up-to-date, lint was then forced to rerun with `./android/gradlew -p android :app:lintDebug --rerun-tasks --console=plain`; all 17 tasks executed and the build succeeded.

The initial forced lint report (`android/app/build/reports/lint-results-debug.xml`, generated by lint 9.5.1 at revision `c76c2d99e79a2253f89671afb3b26a085259e1aa`) contained **245 warnings and no errors** across 17 IDs. This is the original baseline, not the current post-#98 result:

| Gradle lint ID | Warnings | Historical detailed export entries | Source set in initial report |
|---|---:|---:|---|
| `AndroidGradlePluginVersion` | 1 | 1 | other |
| `ApplySharedPref` | 7 | 7 | main |
| `ConstantLocale` | 2 | 2 | main |
| `GradleDependency` | 13 | 13 | other |
| `ModifierParameter` | 2 | 2 | main |
| `MonochromeLauncherIcon` | 2 | 2 | main |
| `NestedWeights` | 1 | 1 | main |
| `NewerVersionAvailable` | 11 | 11 | other |
| `ObsoleteSdkInt` | 4 | 4 | main |
| `PluralsCandidate` | 16 | 16 | main |
| `RtlSymmetry` | 2 | 2 | main |
| `TypographyDashes` | 4 | 4 | main |
| `UnusedAttribute` | 14 | 14 | main |
| `UnusedResources` | 113 | 110 | main |
| `UseKtx` | 48 | 48 | main |
| `UseTomlInstead` | 4 | 4 | other |
| `ViewConstructor` | 1 | 1 | main |
| **Total** | **245** | **244** | **main: 215; other: 30; test: 0** |

Historical counts are from the correspondingly named detailed inspection report. They are not a fresh IDE comparison. The `UnusedResources` count differs by three; because the historical capture date and IDE run scope are unknown, this is a count difference, not proof that three warnings are new or stale. The other 16 overlapping Gradle IDs have matching counts in the initial report. `AndroidLintAppBundleLocaleChanges` has one historical entry but is absent from the initial Gradle report; the fresh IDE status remains unknown.

## Fresh recheck for issue #99

The post-#98 baseline was rerun on 2026-11-14 at revision
`fee7b1ce4b1b35f50c71d7b6ba2a098c7205ade8` (`create-first-release`) with:

`./android/gradlew -p android :app:lintDebug :app:testDebugUnitTest --rerun-tasks --console=plain`

All 44 Gradle tasks executed and the build succeeded. The fresh lint report
contains **7 warnings and 3 hints, with no errors**, across five IDs:

| Gradle lint ID | Warnings | Hints | Source set |
|---|---:|---:|---|
| `AndroidGradlePluginVersion` | 1 | 0 | other |
| `AutoboxingStateCreation` | 0 | 3 | main |
| `NewerVersionAvailable` | 2 | 0 | other |
| `UnusedResources` | 3 | 0 | main |
| `UseKtx` | 1 | 0 | main |
| **Total** | **7** | **3** | **main: 7; other: 3; test: 0** |

The three hints are reported separately from the seven warnings. The current
Gradle result replaces the initial baseline's current-disposition claims below;
the original historical export has not been rerun in Android Studio and cannot
be declared stale from this Gradle comparison.

The current warning categories route to the planned follow-up issues:
`AndroidGradlePluginVersion` and `NewerVersionAvailable` to #107,
`UnusedResources` to #102, and `UseKtx` to #105. `AutoboxingStateCreation` is
an enabled hint, not a warning, and is recorded here without assigning
additional cleanup scope. Historical-only IDE categories remain unverified and
are not presented as current findings.

The same forced run completed **576 unit tests with 0 failures, 0 errors, and
0 skipped**. The report XML and test result XML are generated under ignored
`android/app/build/` paths; this committed document records their verified
summary. The Android Studio product version, inspection scope, and generated
source inclusion remain unavailable because Android Studio is not installed
or available in the checked locations.

### Gradle lint coverage limits

At the #99 measurement below, `android/app/build.gradle.kts` set both
`checkTestSources = false` and `ignoreTestSources = true`; that historical run
therefore contained no test-source findings. Issue #102 changes the settings to
lint test sources and records the new results below.

At the earlier baseline, the following 18 detector IDs were disabled in that
file:

`NullSafeMutableLiveData`, `FlowOperatorInvokedInComposition`, `FrequentlyChangingValue`, `RememberInComposition`, `UnrememberedMutableState`, `AutoboxingStateCreation`, `ProduceStateDoesNotAssignValue`, `OpaqueUnitKey`, `MutableCollectionMutableState`, `StateFlowValueCalledInComposition`, `ComposableNaming`, `RememberReturnType`, `UnrememberedAnimatable`, `FrequentlyChangedStateReadInComposition`, `AutoboxingStateValueProperty`, `CoroutineCreationDuringComposition`, `ReturnFromAwaitPointerEventScope`, and `UnrememberedMutableInteractionSource`.

Those disables were workarounds for known detector crashes caused by a Kotlin
Analysis API ABI mismatch. As documented in the #98 follow-up below, the
detectors were re-enabled. The fresh #99 report includes three
`AutoboxingStateCreation` hints, confirming that this detector is active.
Test-source coverage was added in the #102 follow-up below.

## Historical export reconciliation and inventory

The issue text quotes 2,038 entries. Parsing the distinct local XML files gives **1,324 `<problem>` nodes**: 714 in the aggregate `problems/.xml` report and 610 in the inspection-specific and `unused.xml` reports. There are **16 exact repeated signatures** (same path, line, description, and severity), leaving 1,308 distinct signatures by that definition. The quoted 2,038 equals 1,324 plus the 714-node aggregate, so it appears to count that aggregate a second time. Similar but non-identical findings may still overlap; this is not a semantic deduplication.

The aggregate `problems/.xml` has no inspection IDs: it contains 714 `WARNING` entries, 56 under `src/main` and 658 under `src/test`. The inspection-specific report inventory follows. Where the XML has no ID, the report filename is used as the ID. `main`, `test`, and `other` are inferred from the recorded paths; `other` means neither `src/main` nor `src/test`.

The following column records results from the initial 245-warning Gradle run at
revision `c76c2d99e79a2253f89671afb3b26a085259e1aa`; current Gradle results are
in the fresh #99 recheck above. An absent Gradle result is **not** a dismissal.

| Historical inspection ID / report | Historical severity | Historical entries by source set | Initial Gradle result |
|---|---|---|---|
| `AndroidLintAndroidGradlePluginVersion` | WARNING | other 1 | Reported 1 |
| `AndroidLintAppBundleLocaleChanges` | WARNING | main 1 | No Gradle finding; IDE freshness unavailable |
| `AndroidLintApplySharedPref` | WARNING | main 7 | Reported 7 |
| `AndroidLintConstantLocale` | WARNING | main 2 | Reported 2 |
| `AndroidLintGradleDependency` | WARNING | other 13 | Reported 13 |
| `AndroidLintModifierParameter` | WARNING | main 2 | Reported 2 |
| `AndroidLintMonochromeLauncherIcon` | WARNING | main 2 | Reported 2 |
| `AndroidLintNestedWeights` | WARNING | main 1 | Reported 1 |
| `AndroidLintNewerVersionAvailable` | WARNING | other 11 | Reported 11 |
| `AndroidLintObsoleteSdkInt` | WARNING | main 4 | Reported 4 |
| `AndroidLintPluralsCandidate` | WARNING | main 16 | Reported 16 |
| `AndroidLintRtlSymmetry` | WARNING | main 2 | Reported 2 |
| `AndroidLintTypographyDashes` | WARNING | main 4 | Reported 4 |
| `AndroidLintUnusedAttribute` | WARNING | main 14 | Reported 14 |
| `AndroidLintUnusedResources` | WARNING | main 110 | Reported 113 |
| `AndroidLintUseKtx` | WARNING | main 48 | Reported 48 |
| `AndroidLintUseTomlInstead` | WARNING | other 4 | Reported 4 |
| `AndroidLintViewConstructor` | WARNING | main 1 | Reported 1 |
| `BooleanLiteralArgument` | WEAK WARNING | test 2 | Historical only; IDE freshness unavailable |
| `CanBeParameter` | WARNING | main 1 | Historical only; IDE freshness unavailable |
| `CanBeVal` | WARNING | main 1 | Historical only; IDE freshness unavailable |
| `ConvertLongToDuration` | WARNING | main 4, test 8 | Historical only; IDE freshness unavailable |
| `ConvertTryFinallyToUseCall` | WEAK WARNING | test 4 | Historical only; IDE freshness unavailable |
| `ConvertTwoComparisonsToRangeCheck` | WEAK WARNING | main 1 | Historical only; IDE freshness unavailable |
| `DestructuringDeclaration` | WEAK WARNING | main 6 | Historical only; IDE freshness unavailable |
| `GrazieInspection` | GRAMMAR_ERROR | main 11 | Historical only; IDE freshness unavailable |
| `GrazieStyle` | STYLE_SUGGESTION | main 10 | Historical only; IDE freshness unavailable |
| `IfThenToElvis` | WEAK WARNING | main 1 | Historical only; IDE freshness unavailable |
| `IntroduceWhenSubject` | WEAK WARNING | main 1 | Historical only; IDE freshness unavailable |
| `KDocUnresolvedReference` | WARNING | main 8 | Historical only; IDE freshness unavailable |
| `KotlinConstantConditions` | WARNING: main 6, test 2; WEAK WARNING: main 2 | main 8, test 2 | Historical only; IDE freshness unavailable |
| `KotlinDeprecation` | WARNING | main 39 | Historical only; IDE freshness unavailable |
| `KotlinUnusedImport` | WARNING | main 28, test 15 | Historical only; IDE freshness unavailable |
| `MoveLambdaOutsideParentheses` | WEAK WARNING | main 1 | Historical only; IDE freshness unavailable |
| `PropertyName` | WEAK WARNING | main 184, other 2 | Historical only; IDE freshness unavailable |
| `RedundantIf` | WEAK WARNING | main 3 | Historical only; IDE freshness unavailable |
| `RedundantRequireNotNullCall` | WEAK WARNING | main 1 | Historical only; IDE freshness unavailable |
| `RedundantSuppression` | WARNING | test 1 | Historical only; IDE freshness unavailable |
| `RedundantUnitExpression` | WARNING | test 1 | Historical only; IDE freshness unavailable |
| `RegExpSimplifiable` | WEAK WARNING | main 1 | Historical only; IDE freshness unavailable |
| `RemoveExplicitTypeArguments` | WEAK WARNING | main 4, test 6 | Historical only; IDE freshness unavailable |
| `RemoveRedundantQualifierName` | WARNING | main 11, test 17 | Historical only; IDE freshness unavailable |
| `ReplaceIsEmptyWithIfEmpty` | WEAK WARNING | main 1 | Historical only; IDE freshness unavailable |
| `ReplaceJavaStaticMethodWithKotlinAnalog` | WEAK WARNING | main 4 | Historical only; IDE freshness unavailable |
| `ReplaceWithOperatorAssignment` | WEAK WARNING | main 6 | Historical only; IDE freshness unavailable |
| `RunBlocking` | WARNING | test 1 | Historical only; IDE freshness unavailable |
| `SameParameterValue` | WARNING | test 2 | Historical only; IDE freshness unavailable |
| `SameReturnValue` | WARNING | main 2 | Historical only; IDE freshness unavailable |
| `SelfAssignment` | WARNING | test 1 | Historical only; IDE freshness unavailable |
| `SimplifyBooleanWithConstants` | WEAK WARNING | main 1 | Historical only; IDE freshness unavailable |
| `SpellCheckingInspection` | TYPO | main 61, test 96, other 6 | Historical only; IDE freshness unavailable |
| `UnnecessaryOptInAnnotation` | WEAK WARNING | main 11, test 1 | Historical only; IDE freshness unavailable |
| `UnnecessaryVariable` | WEAK WARNING | main 4 | Historical only; IDE freshness unavailable |
| `UnstableApiUsage` | WARNING | other 5 | Historical only; IDE freshness unavailable |
| `UnusedExpression` | WARNING | test 1 | Historical only; IDE freshness unavailable |
| `UnusedFlow` | WARNING | test 1 | Historical only; IDE freshness unavailable |
| `UnusedSymbol` | WARNING | main 41 | Historical only; IDE freshness unavailable |
| `UnusedVariable` | WARNING | main 5, test 1 | Historical only; IDE freshness unavailable |
| `UnusedVersionCatalogEntry` | WARNING | other 1 | Historical only; IDE freshness unavailable |
| `UsePropertyAccessSyntax` | WEAK WARNING | main 1 | Historical only; IDE freshness unavailable |
| `UselessCallOnNotNull` | WARNING | main 2 | Historical only; IDE freshness unavailable |
| `VariableInitializerIsRedundant` | WARNING | main 1 | Historical only; IDE freshness unavailable |
| `XmlUnusedNamespaceDeclaration` | WARNING | main 1 | Historical only; IDE freshness unavailable |
| `unused.xml` (no single inspection ID) | WARNING | main 182, test 260 | Cross-inspection unused report; IDE freshness unavailable |

## Unit test baseline

The requested Gradle command completed `:app:testDebugUnitTest` successfully. The generated XML test reports total **572 tests, 0 failures, 0 errors, and 0 skipped**.

## Remaining verification

- A fresh Android Studio Inspect Code run remains unavailable in this environment. It is not possible here to confirm which historical IDE findings are current, stale, duplicated semantically, or affected by generated-file scope.
- Re-run Inspect Code in Android Studio using the intended `Project Default` profile and record its product version, scope, generated/test source inclusion, and fresh results before assigning dispositions to the historical-only rows.
- No finding has been dismissed solely because Gradle lint does not report it.
- No glossary or ADR change is relevant to this baseline-only task.

## Issue #94 follow-up — 2026-11-14

Issue #94's listed UI, resource and localization findings were checked against
the current source and the ignored local inspection export. After implementation,
a forced `:app:lintDebug --rerun-tasks` completed with **79 warnings and no
errors**. None of the issue's Gradle lint IDs remain in that report:
`ConstantLocale`, `ModifierParameter`, `MonochromeLauncherIcon`,
`NestedWeights`, `ObsoleteSdkInt`, `PluralsCandidate`, `RtlSymmetry`,
`TypographyDashes`, `UnusedAttribute`, and `ViewConstructor`. The unrelated
existing warnings are `AndroidGradlePluginVersion` (1), `GradleDependency` (13),
`NewerVersionAvailable` (10), `UnusedResources` (3), `UseKtx` (48), and
`UseTomlInstead` (4). These counts are from the forced Gradle lint report, not a
fresh Android Studio inspection.

The changes add Android plurals and quantity-aware formatting in English,
German and Spanish; use the current Compose locale for event timestamps; add
adaptive launcher monochrome assets; fix the listed widget layout symmetry and
nested weight; remove obsolete SDK guards and namespace usage; and document
compatibility-only resource attributes with narrow lint suppressions. The
runtime locale implementation already disables bundle language splits, so no
Play Core language-download code was added.

Validation completed: 53 focused unit tests passed (0 failures, errors or
skips), `:app:lintDebug` passed, and `:app:assembleDebug` passed. Resource-key
parity was verified across the three locale files. Android Studio Inspect Code
and device/emulator checks were not available, so IDE-only freshness and device
rendering/accessibility remain unverified. The Gradle lint configuration still
excludes test sources and disables the detectors documented above.

## Issue #96 follow-up — 2026-11-14

The supplied IDE export is still historical; Android Studio is not installed in
this environment, so no fresh IDE inspection or claim that all 163 spelling
entries are current is made. The source-backed KDoc and grammar findings were
triaged against the current files: broken links were changed to code references
or corrected to the actual API, stale calendar-detail documentation was
updated, and awkward repository/push-status comments were clarified.

A project dictionary now covers the TimeLeaf name, iCalendar recurrence
properties, and Android/Compose terminology. Other export entries were retained
as valid text or identifiers: German and Spanish translations; the deliberate
partial-name test input; API/test fixture values; Windows wrapper and Android
platform tokens; Kotlin and Compose terms; and valid dialect variants such as
“afterwards,” “colour,” “cancelled,” and “centre.” The `0..Int.MAX_VALUE`
range, the `save` callback name, and the natural phrase “ever changing” are
also intentional. No translated string values or format placeholders were
changed.

Validation completed: `:app:lintDebug` passed with 30 warnings and no errors;
`:app:testDebugUnitTest` passed all 576 tests with no failures, errors, or skips.

## Issue #97 follow-up — 2026-11-14

The Android lint version checks suggested newer stable versions for AndroidX
Core KTX, the Compose BOM/UI, Navigation Compose, Room, WorkManager, DataStore,
OkHttp/MockWebServer, Robolectric, MockK, and the UnifiedPush connector. Those
library versions were updated together in the version catalog so related
components remain aligned. The resolved dependency graph was checked after the
updates, including the version-catalog-managed Mockito dependencies.

The Gradle wrapper suggestion is for Gradle 9.9.1 (the lint ID is
`AndroidGradlePluginVersion`, but its finding is in
`gradle-wrapper.properties`, not the AGP declaration). It was deferred: the
current Gradle 9.7.0 build is verified, while 9.9.1 is outside the tested
Gradle range in Kotlin's compatibility guidance, and this repository's
AGP/Kotlin Compose/KSP combination has not been verified against 9.9.1. The
Kotlin Compose plugin suggestion (2.4.21) was likewise deferred because it is a
toolchain change coupled to AGP and KSP; the available compatibility guidance
does not establish this AGP 9.5.1 pairing. Mockito-Kotlin 6.4.0 is a major
upgrade and remains deferred. The resolved graph showed Mockito Core 5.11.0
being raised to 5.12.0 by Mockito-Kotlin, so the direct Mockito Core
dependency was updated to 5.24.0 within the existing major version. Both
Mockito dependencies are now managed through the version catalog.

The final debug build, unit-test, and lint gate completed successfully. All 576
unit tests passed with no failures, errors, or skips.

The five `UnstableApiUsage` records were reviewed individually by source. The
`bundle.language.enableSplit = false` setting is retained because language
splits would change the established locale-resource packaging behavior.
`RepositoriesMode.FAIL_ON_PROJECT_REPOS` and the settings-level repository
declaration are retained to enforce the root Google/Maven Central repository
policy; Gradle marks these settings APIs incubating, and there is no equivalent
stable API that preserves the same enforcement. Direct official release-note
fetches were unavailable through the environment proxy, so no additional
release-note or device-runtime compatibility is claimed beyond the validation
below. Release signing is not configured and no Android device is attached, so
release-build and device-runtime checks were unavailable.

## Issue #98 follow-up — 2026-11-14

The previously disabled Compose/lifecycle lint detectors were re-enabled. An
initial lint run with all detectors and test sources enabled completed analysis
without detector crashes, but failed on seven test-source errors (one
`ThreadConstraint`, two `WrongConstant`, one `RememberInComposition`, and
three `RestrictedApi` findings), alongside 46 test-source warnings and six
hints. These findings are confined to test fixtures and test-only API usage;
test sources therefore remain excluded from the lint gate.

With all detectors enabled for production sources, `:app:lintDebug` passes with
no errors (seven warnings and three hints remain). The test-source exclusion is
intentional; CI still compiles and runs the complete unit-test suite.
`.github/workflows/android-tests.yml` now runs `:app:assembleDebug`,
`:app:lintDebug`, and `:app:testDebugUnitTest` for Android pull requests, while
preserving the optional test filter for manual dispatch.

Android Studio is unavailable in this environment, so the IDE inspection from
the historical baseline was not rerun. Its uncategorized XML findings have not
been revalidated; the CI gate covers the configured Gradle lint scope and does
not claim equivalent IDE inspection coverage.

## Issue #100 follow-up — 2026-11-14

The official compatibility tables were checked before changing the build
plugins. Kotlin 2.4.21 is the newest stable KGP in the Kotlin documentation;
its fully supported range is Gradle 7.6.3–9.7.0 and AGP 8.5.2–9.3.1. AGP 9.3
requires Gradle 9.5.0 or newer and supports API 37. The selected compatible
toolchain is therefore:

| Component | Selected version | Decision |
|---|---:|---|
| Gradle wrapper | 9.7.0 | Maximum fully supported by KGP 2.4.21 and satisfies AGP 9.3's minimum. Gradle 9.9.1 is newer but outside the documented KGP range. |
| Android Gradle Plugin | 9.3.1 | Highest AGP version in the KGP 2.4.21 compatibility table; supports API 37. AGP 9.5.1 is outside that table. |
| Kotlin / Compose compiler plugin | 2.4.21 | Matches the Kotlin version as required by the Compose compiler plugin setup. |
| KSP | 2.3.14 | Latest stable KSP release; the selected plugin version compiled and processed Room sources successfully. |
| Hilt | 2.60.1 | Still the latest Dagger release; no change needed. |
| Room | 2.8.5 | Still the latest stable Room release; no change needed. |
| Android SDK | compile/target 37 | Supported by AGP 9.3. |

AGP 9.3.3 is also suggested by lint, but the official KGP table currently
specifies support only through AGP 9.3.1. It is deferred rather than claiming
an undocumented pairing. Revisit AGP and wrapper suggestions when the official
Kotlin compatibility range includes a newer AGP/Gradle combination. Mockito
Kotlin 6.4.0 remains deferred as a major-version upgrade; the existing 5.x
dependency is retained.

The five historical `UnstableApiUsage` findings were checked against current
source. `bundle.language.enableSplit = false` remains necessary to preserve
the app's established locale-resource packaging behavior. The four settings
findings concern `RepositoriesMode.FAIL_ON_PROJECT_REPOS` and the settings
repository declaration, which enforce the root Google/Maven Central-only
policy; no stable replacement preserving that policy was identified. No broad
suppression was added.

Validation completed with
`./android/gradlew -p android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain`:
all 60 tasks succeeded, including all **576 tests** (0 failures, errors, or
skips). Dependency insight resolved Room 2.8.5 and Hilt 2.60.1. Lint passed
with 7 warnings and 3 hints: two toolchain version suggestions, one deferred
Mockito Kotlin major upgrade, three `AutoboxingStateCreation` hints, three
unused resources, and one `UseKtx` suggestion. The report XML is generated
under the ignored `android/app/build/` directory.

`:app:assembleRelease` could not be verified: the build requires release
signing configuration (`android/key.properties` or `TIMELEAF_KEYSTORE_*`
environment variables), which is not available here. Release shrinking and
signing remain unverified.

Official references:

- [Kotlin Gradle plugin compatibility table](https://kotlinlang.org/docs/gradle-configure-project.html#apply-the-plugin)
- [AGP 9.3 release notes and compatibility](https://developer.android.com/build/releases/agp-9-3-0-release-notes)
- [AGP 9.5 release notes and compatibility](https://developer.android.com/build/releases/agp-9-5-0-release-notes)
- [Compose compiler plugin setup](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler)
- [Gradle 9.9.1 release notes](https://docs.gradle.org/9.9.1/release-notes.html)
- [KSP 2.3.14 release](https://github.com/google/ksp/releases/tag/2.3.14)
- [Room 2.8.5 release](https://developer.android.com/jetpack/androidx/releases/room#2.8.5)
- [Dagger/Hilt 2.60.1 release](https://github.com/google/dagger/releases/tag/dagger-2.60.1)

## Issue #101 follow-up — 2026-11-14

The only test-dependency version warning in the fresh Gradle baseline was
Mockito-Kotlin. It was upgraded from 5.4.0 to the latest stable 6.4.0; the
release notes list additive APIs (`spyObject` and `InOrder` verification for
static mocks) and no removed APIs. Mockito-Kotlin's 6.4.0 POM requests
Mockito-Core 5.23.0. The direct Mockito-Core dependency remains at 5.24.0,
which is the latest stable Mockito release, and Gradle selects 5.24.0 by
conflict resolution. No other test dependency had a current version warning
requiring a change.

The full Android unit-test suite exercises the Mockito-Kotlin call sites across
repository and persistence tests. Validation passed:
`./android/gradlew -p android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain`
completed successfully, with **576 tests, 0 failures, 0 errors, and 0 skipped**.
The lint report was then forced to rerun with
`./android/gradlew -p android :app:lintDebug --rerun-tasks --console=plain`;
the Mockito-Kotlin `NewerVersionAvailable` warning is gone. Nine findings
remain: two toolchain version warnings, three `AutoboxingStateCreation`
hints, three unused resources, and one `UseKtx` warning. The resolved test
graph was checked with `dependencyInsight`; Mockito-Core 5.24.0 wins over the
5.23.0 request from Mockito-Kotlin 6.4.0.

References: [Mockito-Kotlin 6.4.0 release](https://github.com/mockito/mockito-kotlin/releases/tag/v6.4.0),
[Mockito 5.24.0 release](https://github.com/mockito/mockito/releases/tag/v5.24.0),
and [Mockito-Kotlin 6.4.0 POM](https://repo.maven.apache.org/maven2/org/mockito/kotlin/mockito-kotlin/6.4.0/mockito-kotlin-6.4.0.pom).

## Issue #102 follow-up — 2026-11-14

Test-source lint is now enabled in `android/app/build.gradle.kts` with
`checkTestSources = true` and `ignoreTestSources = false`. The first enabled
run found 6 errors, 45 warnings and 6 hints. After fixing the findings while
preserving test behavior, a forced
`./android/gradlew -p android :app:lintDebug --rerun-tasks` completed with
**0 errors, 3 warnings and 3 hints**; no findings remain in test sources.

The test fixes replace ambiguous preference-mode matchers, use synchronous
AndroidX preference edits where tests depend on immediate writes, adopt KTX
graphics/view/URI helpers, use primitive Compose state, and avoid a static
Context reference. A narrowly scoped `RestrictedApi` suppression remains on
the WorkManager test that must inspect generated `WorkSpec` scheduling fields;
the public `WorkInfo` API does not expose those fields, so removing the
assertions would weaken the test.

The remaining findings are outside test sources: two
`AndroidGradlePluginVersion` warnings recommend Gradle 9.9.1 and AGP 9.5.1,
which remain outside the selected Kotlin 2.4.21 compatibility range documented
under #100; `MonthWidgetData.kt` has a `UseKtx` warning because its synchronous
`commit()` result is returned to the caller; and three
`AutoboxingStateCreation` hints remain in main sources. The overall lint task
passes, but the issue's zero-warning acceptance criterion is not met. The
toolchain findings need a compatible upstream version matrix before they can
be cleared without an unsupported upgrade or broad suppression, so #102
remains open.

Validation completed: `:app:testDebugUnitTest` and `:app:assembleDebug`
succeeded. The release-signing limitations documented under #100 are unrelated
to this issue. Lint and test reports remain in ignored `android/app/build/`.

## Issue #103 follow-up — 2026-11-14

The three resource strings remain in English, German and Spanish. The widget
empty-state test uses `widget_month_no_tasks`; the design tests use
`event_files_empty` and `event_detail_status` in negative UI assertions. They
are therefore useful test fixtures, not removable dead resources. The current
Gradle lint report no longer reports `UnusedResources` for them.

The `MonthWidgetStore.sync` path still returns the synchronous `commit()`
result, which is part of its `Boolean` contract and is asserted along with the
persisted snapshot in `MonthWidgetSyncTest`. Since the KTX `edit` helper
returns `Unit`, the direct commit is isolated in a helper with a narrowly
scoped `UseKtx` suppression and an explanation; the write ordering and
return-value semantics are unchanged. The three integer states now use
`mutableIntStateOf`; the draft saver uses `intValue` for reads and writes to
avoid introducing autoboxing warnings.

The app's bundle configuration sets `language.enableSplit = false`, and
`:app:bundleDebug` generated a debug AAB successfully. The fresh Gradle lint
report has **0 errors, 0 hints, and 2 warnings**, both toolchain version
recommendations already deferred under #100; it reports no
`AndroidLintAppBundleLocaleChanges` finding. The three resource findings, the
`UseKtx` warning and the `AutoboxingStateCreation` hints are absent.

Validation completed with `:app:testDebugUnitTest`, `:app:assembleDebug`,
`:app:bundleDebug`, and `:app:lintDebug`. Android Studio is not available for
the requested fresh IDE inspection, and release/device checks were not run;
release signing remains unavailable as recorded under #100. The historical
IDE-only locale finding is therefore unverified rather than dismissed, so
#103 remains open pending those checks.

## Issue #104 follow-up — 2026-11-14

No declarations were removed. The issue's candidate inventory comes from the
local, gitignored historical IDE export; Android Studio is unavailable here,
so a fresh Inspect Code run including test sources and generated/framework
entry points could not be produced. The current Gradle lint report does not
contain `UnusedSymbol` or `UnusedVariable` findings (and no longer reports
`UnusedResources`), but that is not evidence that the IDE-only findings are
stale or false positives.

Removing declarations from the historical list without current source
locations and usage analysis could break Retrofit, Hilt, Room migrations,
reflection, manifests or test contracts. No broad inspection suppression was
added. Issue #104 remains open pending a fresh Android Studio inspection so
each current finding can be reviewed and verified individually.

## Issue #105 follow-up — 2026-11-14

No source or suppression changes were made. The listed categories are IDE/Kotlin
inspections, and the only detailed candidates come from the historical local
export. Gradle lint does not provide a fresh result for those inspections;
the successful `:app:compileDebugKotlin`, unit-test, and `:app:lintDebug` runs
therefore cannot establish whether each old candidate remains current.

No required suppression was removed and no API/style change was made based on
stale line locations. Issue #105 remains open until a fresh Android Studio
inspection identifies current candidates for individual review.

## Issue #106 follow-up — 2026-11-14

No text, translation, generated wrapper or inspection configuration was
changed. The spelling, Grazie and style counts are from the historical
gitignored IDE export; Android Studio is unavailable for the fresh
Main-and-Tests inspection required to distinguish current errors from valid
technical terms, language variants and stale findings.

Without current locations and inspection context, changing text risks altering
API terminology, translations or format placeholders. No dictionary
suppression or broad inspection setting was added. Issue #106 remains open
pending a fresh IDE inspection and review of its current findings.

## Issue #107 follow-up — 2026-11-14

The Android PR workflow already runs `:app:assembleDebug`, `:app:lintDebug`
and `:app:testDebugUnitTest`, and uploads reports. Test-source lint is now
enabled. The current local equivalents pass, but `warningsAsErrors` remains
false because lint still reports two `AndroidGradlePluginVersion` warnings:
Gradle 9.9.1 and AGP 9.5.1 are outside the selected Kotlin 2.4.21 compatibility
range documented under #100. Turning warnings into errors would make the
existing Android CI job fail; globally disabling or baselining this check
would contradict the issue's no-hidden-findings criterion.

The remaining historical IDE categories have not been refreshed because
Android Studio is unavailable. The overall inventory and manual release/IDE
inspection gate therefore cannot be certified, and the dependent work in
#102–#106 is not fully accepted. No CI suppression or workflow change was
added to claim a zero-warning result. Issue #107 remains open until compatible
toolchain versions and fresh IDE findings allow the complete gate to pass.

## Toolchain upgrade — 2026-11-15

At the user's request, Gradle was upgraded to 9.9.1 and AGP to 9.5.1 while
Kotlin and the Compose compiler plugin remain on 2.4.21. This combination is
outside the maximum fully supported Gradle and AGP versions in the
[Kotlin compatibility table](https://kotlinlang.org/docs/gradle-configure-project.html#gradle),
rechecked on 2026-11-15. Passing tests do not establish upstream support.

A fresh `:app:lintDebug --rerun-tasks` reported zero findings, including test
sources. `warningsAsErrors` is now enabled and the Android CI report check
rejects all lint findings instead of allowing the two former version
advisories. The combined `:app:assembleDebug :app:testDebugUnitTest
:app:lintDebug --console=plain` run passed with 585 tests and zero lint
findings. CI itself, release shrinking and device behavior were not verified.
The build still emits Kotlin deprecation warnings, a unit-test manifest merge
warning and JVM class-sharing warnings; these are not lint findings.

The fresh Android Studio inspection remains outstanding, so #104 and the IDE
coverage portion of #107 cannot be considered complete from this run.

## Unused UI entry points — 2026-11-15

The reported device-calendar settings and overlay are now connected to Profile
and Calendar. Device events remain read-only and local. Task conflicts are
shown on the task board and can be deferred or resolved; failed and stale
resolutions retain the pending local changes. Widget quick-add and notification
event intents use the existing navigation request queue rather than the two
unconsumed buses, which were removed.

The debug build, all 611 unit tests, and main/test Gradle lint passed; lint
reported zero findings. Compilation still reports existing deprecation warnings
for AndroidX Security Crypto APIs. No fresh Android Studio inspection, signed
release, device permission/provider test, or visual device inspection was
performed. The IDE-specific warnings must still be verified in a new inspection,
and the existing background task-create replay race is not covered by this change.
