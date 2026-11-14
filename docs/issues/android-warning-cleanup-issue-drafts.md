# Android Warning Cleanup: Proposed GitHub Issues

Destination: `Pr3st0n007/TimeLeaf`. These are local drafts, not published issues.
Publish only after the user approves this destination and these drafts. The order
below is the intended execution order; replace draft references with issue links
after publication. Do not interpret publication as implementation approval.

The supplied Android Studio inspection export contains 2,038 problem entries,
including weak warnings and possible duplicates. It is a historical snapshot,
not a verified current count. Its `file://$PROJECT_DIR$` paths are relative to
the Android project root. The `problems/` export may not be available in a later
session or on GitHub: retain or attach it if shareable, or regenerate it before
working. Never claim that every reported entry is an actionable warning.

Related completed work: #87 (inspection warning cleanup), #85 (Compose locale and
modifier inspections), #86 (release resource shrinking), #79 (Spanish plurals),
and #60 (Android localization). Recheck current code and avoid repeating or
undoing those changes. Counts below describe the supplied export only.

## Issue 1: Android: Establish a fresh warning baseline

**Problem and goal**

The supplied inspection export may be stale and includes IDE findings that Gradle
lint does not necessarily report. Establish a reproducible baseline before
changing code, including test sources and the active IDE inspection profile.

**Scope**

- Record the revision, environment, Android Studio inspection profile and scope,
  and whether generated files and test sources are included.
- Run a fresh Android Studio Inspect Code pass and Gradle debug lint; inventory
  findings by inspection ID, severity, source set, and disposition. Compare the
  results with the supplied export and identify duplicates and stale entries.
- Run the existing Android unit tests to record their starting state. Note that
  current Gradle lint ignores test sources and disables several detectors in
  `android/app/build.gradle.kts`; do not claim these checks ran.
- Preserve existing local changes. Record failures or unavailable tools rather
  than changing project behavior to obtain a clean baseline.

**Acceptance criteria**

- [ ] A dated baseline identifies current findings and differences from the
      supplied snapshot, or explicitly identifies inaccessible checks.
- [ ] Disabled detectors, excluded source sets, test results and tooling versions
      are documented; the later issues have a practical inventory to work from.
- [ ] No warnings are dismissed merely because they are absent from Gradle lint.

**Verification**: `./android/gradlew -p android :app:lintDebug :app:testDebugUnitTest --console=plain`, plus a fresh Android Studio Inspect Code run. Record failures independently.

## Issue 2: Android: Investigate potentially behavioral inspection warnings

**Problem and goal**

Some reported warnings could affect app behavior or tests. Triage each current
finding before applying automated fixes. Start after Issue 1's baseline.

**Scope**

Review `UnusedFlow`, `UnusedExpression`, `SelfAssignment`,
`KotlinConstantConditions`, `RunBlocking`, `UselessCallOnNotNull`, and
`AndroidLintApplySharedPref`. Examine context, thread and persistence semantics;
in particular, don't replace `commit()` with `apply()` without checking whether
durability, ordering or a return value is needed. The exported `UnusedFlow` is
in a test, where mocking or verification may explain the warning.

**Acceptance criteria**

- [ ] Every current finding in these categories is fixed, identified as stale,
      or documented as intentional with a narrowly scoped justification.
- [ ] Behavior changes have regression tests, including any affected widget
      persistence or coroutine behavior; public behavior is otherwise preserved.
- [ ] Relevant focused tests, Kotlin compilation and lint are run or blockers
      are reported.

**Verification**: Run affected unit tests with `:app:testDebugUnitTest --tests '<test class>'`, then `:app:compileDebugKotlin` and `:app:lintDebug` using the Android Gradle wrapper.

## Issue 3: Android: Migrate deprecated APIs without changing behavior

**Problem and goal**

The snapshot contains 39 `KotlinDeprecation` entries, including deprecated
UnifiedPush calls and Hilt Compose imports. Some entries describe redundant
syntax rather than deprecated APIs. Recheck the current findings and migrate
supported replacements in small, compatible groups after Issue 1.

**Acceptance criteria**

- [ ] Current deprecated imports and calls are migrated where supported, with
      required dependencies and compatibility verified; redundant syntax is handled
      without altering nullability or behavior.
- [ ] Push registration, ViewModel creation and other affected flows retain their
      behavior and have relevant regression coverage.
- [ ] Findings that cannot yet be migrated have a specific reason and follow-up;
      no blanket deprecation suppression is added.

**Verification**: Run affected unit tests, `:app:compileDebugKotlin` and `:app:lintDebug`; run device checks for push or UI behavior when available and record any gap.

## Issue 4: Android: Triage unused declarations and resources safely

**Problem and goal**

The export reports 714 entries in `.xml`, 442 in `unused.xml`, 41
`UnusedSymbol` and 110 `AndroidLintUnusedResources` entries. These counts may
overlap. Some declarations are invoked by Android, Hilt, Retrofit, serialization,
reflection, tests or resource shrinking and must not be deleted blindly.

**Scope**

After Issue 1, check usages in main, test, generated and manifest code; check
dynamic resource lookup, locale variants and release shrinker rules. Review
`UnusedVariable` and `UnusedVersionCatalogEntry` too. Remove only verified dead
items, including corresponding translations where appropriate. Preserve API and
persistence contracts.

**Acceptance criteria**

- [ ] Each current finding is removed safely, confirmed stale, or retained with
      a documented narrowly scoped false-positive disposition.
- [ ] Framework entry points, injected fields, Retrofit parameters and dynamically
      accessed resources are preserved unless their removal is proven safe.
- [ ] Relevant resource and behavior tests pass; debug build and lint are checked.
- [ ] Release shrinking is verified when signing/build prerequisites are
      available; otherwise the unverified release risk is recorded.

**Verification**: Run affected tests, `:app:assembleDebug` and `:app:lintDebug`; perform a release shrink/build check where configured and verify affected screens/widgets.

## Issue 5: Android: Resolve property naming warnings while preserving wire formats

**Problem and goal**

The export contains 186 `PropertyName` findings, many on snake_case API DTO
fields, plus build-script constants. Kotlin naming cleanup must not change JSON,
database fields, or other external contracts. Start after Issue 1.

**Acceptance criteria**

- [ ] Current findings are reviewed by declaration type; safe local names follow
      project conventions, and intentional names have a specific disposition.
- [ ] Any renamed serialized property uses the existing serializer's explicit
      wire-name mechanism; persisted data and public API names remain unchanged.
- [ ] Tests cover representative request and response JSON, nullable/default
      values and any affected persistence or token-refresh paths.
- [ ] Compilation and relevant tests pass, or remaining blockers are recorded.

**Verification**: Run focused serialization and repository tests, `:app:compileDebugKotlin` and `:app:lintDebug`; compare actual serialized JSON keys before and after.

## Issue 6: Android: Resolve UI, resource and localization inspections

**Problem and goal**

Review remaining Android lint warnings against the fresh baseline without
regressing localization, accessibility, widget behavior or Compose layout.
Prior work in #60, #79 and #85 may already cover some exported entries.

**Scope**

Triage `AndroidLintConstantLocale`, `AndroidLintPluralsCandidate`,
`AndroidLintRtlSymmetry`, `AndroidLintTypographyDashes`,
`AndroidLintModifierParameter`, `AndroidLintMonochromeLauncherIcon`,
`AndroidLintNestedWeights`, `AndroidLintViewConstructor`,
`AndroidLintUnusedAttribute`, `AndroidLintObsoleteSdkInt`,
`AndroidLintAppBundleLocaleChanges`, and `XmlUnusedNamespaceDeclaration`.
Confirm the effective bundle configuration before changing runtime locale
handling; the current build script already sets `enableSplit = false`.

**Acceptance criteria**

- [ ] Each current finding is fixed or documented as stale/intentional; plural
      resources are grammatically appropriate in all supported locales.
- [ ] Affected UI and widgets remain usable on supported API levels, with RTL,
      locale changes and accessible layout checked where relevant.
- [ ] Tests and lint cover changed code; device or emulator checks not performed
      are explicitly reported.

**Verification**: Run affected resource/UI unit tests and `:app:lintDebug`; inspect affected screens or widgets in relevant locales, RTL and API levels where available.

## Issue 7: Android: Clean up safe Kotlin and Gradle style findings

**Problem and goal**

After Issue 1, resolve remaining low-risk syntax and IDE suggestions without
bulk changes that alter semantics. Inspect each finding rather than accepting all
quick fixes. Coordinate with Issues 2-6 to avoid duplicate work.

**Scope**

Review `KotlinUnusedImport`, `AndroidLintUseKtx`, `AndroidLintUseTomlInstead`,
`BooleanLiteralArgument`, `CanBeParameter`, `CanBeVal`,
`ConvertLongToDuration`, `ConvertTryFinallyToUseCall`,
`ConvertTwoComparisonsToRangeCheck`, `DestructuringDeclaration`,
`IfThenToElvis`, `IntroduceWhenSubject`, `MoveLambdaOutsideParentheses`,
`RedundantIf`, `RedundantRequireNotNullCall`, `RedundantSuppression`,
`RedundantUnitExpression`, `RegExpSimplifiable`, `RemoveExplicitTypeArguments`,
`RemoveRedundantQualifierName`, `ReplaceIsEmptyWithIfEmpty`,
`ReplaceJavaStaticMethodWithKotlinAnalog`, `ReplaceWithOperatorAssignment`,
`SameParameterValue`, `SameReturnValue`, `SimplifyBooleanWithConstants`,
`UnnecessaryOptInAnnotation`, `UnnecessaryVariable`, `UsePropertyAccessSyntax`,
and `VariableInitializerIsRedundant`.

**Acceptance criteria**

- [ ] Current findings in the listed categories are fixed or justified; code
      behavior, APIs, regex semantics and dependency resolution remain unchanged.
- [ ] Suppressions are removed only if the underlying warning is absent under
      the intended tools and configuration.
- [ ] Kotlin compilation, affected tests and lint pass or failures are recorded.

**Verification**: Run `:app:compileDebugKotlin`, affected `:app:testDebugUnitTest` tests and `:app:lintDebug`; rerun the relevant IDE inspections.

## Issue 8: Android: Resolve spelling, grammar and KDoc findings

**Problem and goal**

The snapshot contains 163 `SpellCheckingInspection`, 11 `GrazieInspection`,
10 `GrazieStyle` and 8 `KDocUnresolvedReference` entries. Review current
findings without changing technical identifiers or user-facing meaning.

**Acceptance criteria**

- [ ] Genuine spelling, grammar and documentation-link errors are corrected.
- [ ] Valid project/domain terms are retained and, where appropriate, added to
      the project dictionary or narrowly excluded with a reason.
- [ ] User-facing translations and format placeholders are preserved; affected
      resource checks or tests pass.

**Verification**: Rerun the affected IDE inspections; run `:app:lintDebug` and relevant resource tests if Android resources change.

## Issue 9: Android: Review dependency and Gradle version warnings

**Problem and goal**

The snapshot includes `AndroidLintGradleDependency`,
`AndroidLintNewerVersionAvailable`, `AndroidLintAndroidGradlePluginVersion`
and `UnstableApiUsage`. Newer is not automatically compatible or required.
Coordinate with Issues 3 and 7 and establish a fresh baseline first.

**Acceptance criteria**

- [ ] Each current version suggestion is assessed against available stable
      releases, release notes, Android SDK, AGP, Kotlin, KSP, Compose, Hilt and Room
      compatibility; related upgrades are grouped where necessary.
- [ ] Accepted upgrades compile and pass relevant unit tests and lint; deferred
      upgrades include a concrete compatibility reason or follow-up.
- [ ] Incubating Gradle API warnings are reviewed individually. Existing
      repository and bundle behavior is preserved; intentional usage is documented.
- [ ] Dependency resolution and debug build are verified; release checks and
      device tests are recorded when available.

**Verification**: Run `:app:assembleDebug`, `:app:testDebugUnitTest` and `:app:lintDebug`; inspect dependency resolution and verify affected release or runtime paths where feasible.

## Issue 10: Android: Re-enable inspection coverage and prevent warning regressions

**Problem and goal**

After Issues 1-9, verify that remaining findings have explicit dispositions and
establish a maintainable regression gate. The current build disables multiple
lint detectors due to a documented ABI incompatibility and excludes test sources;
a passing lint task does not demonstrate full inspection coverage.

**Acceptance criteria**

- [ ] Re-run the same IDE inspection scope and Gradle lint as Issue 1; compare
      every category from the baseline, including uncategorized `.xml` findings.
      No current finding is left untriaged.
- [ ] Genuine findings are fixed; intentional or false-positive findings are
      narrowly documented or suppressed with a reason. No blanket disabling solely
      to make the count zero.
- [ ] Investigate detector compatibility and re-enable checks that work. Record
      each remaining disabled check, test-source exclusion, reason, and follow-up.
- [ ] Add or update an appropriate CI gate for the checks that can reliably run;
      document any IDE-only checks and avoid claiming unsupported coverage.
- [ ] Full Android unit tests, debug build and configured lint gate are run;
      report remaining failures or unverified device/release checks.

**Verification**: Run `./android/gradlew -p android :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --console=plain`, the configured CI gate, and the matching Android Studio inspection; compare results to Issue 1.
