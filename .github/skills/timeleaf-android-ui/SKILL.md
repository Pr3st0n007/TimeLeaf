---
name: timeleaf-android-ui
description: "Design, beautify, audit, and implement TimeLeaf Android UI with Kotlin Jetpack Compose and Material 3. Use when improving Android screens, calendar layout, task cards, navigation, dialogs, colors, typography, spacing, dark mode, accessibility, text overflow, or screenshot rendering tests. Triggers: android ui, make app beautiful, polish android, redesign screen, compose design system, UI UX review, fix mobile layout. Complements timeleaf-android; does not own backend, database, or sync implementation."
argument-hint: "Screen or UI problems to improve, optional screenshot/reference, and whether to audit or implement."
---

# TimeLeaf Android UI

## Purpose And Inspiration

Use a design-system-first, evidence-driven workflow to make TimeLeaf feel cohesive,
readable, and native to Android. Inspired by the product-aware recommendations,
shared design rules, screen-specific adaptations, and pre-delivery checks in
[UI UX Pro Max](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill).
This is an original TimeLeaf workflow, not an installation of that project's
search engine, style catalog, or design-system generator. No external package or
network access is required to use it.

## Local Sources Of Truth

Read only the relevant screen, its nearest shared component, and its tests first.
Verify current contents; names and implementations can change.

- [Theme.kt](../../../android/app/src/main/kotlin/com/timeleaf/ui/theme/Theme.kt): `TimeLeafTheme` and semantic Material 3 color schemes.
- [Type.kt](../../../android/app/src/main/kotlin/com/timeleaf/ui/theme/Type.kt): existing typography scale.
- [CalendarScreen.kt](../../../android/app/src/main/kotlin/com/timeleaf/ui/calendar/CalendarScreen.kt): calendar presentation.
- [TaskListScreen.kt](../../../android/app/src/main/kotlin/com/timeleaf/ui/tasks/TaskListScreen.kt): `TaskCard` and task presentation.
- [MainActivity.kt](../../../android/app/src/main/kotlin/com/timeleaf/ui/MainActivity.kt): `BottomNavigationBar` and navigation presentation.
- [DesignRenderingTest.kt](../../../android/app/src/test/kotlin/com/timeleaf/ui/design/DesignRenderingTest.kt): Compose interactions and Robolectric screenshots.
- [Android implementation skill](../timeleaf-android/SKILL.md): consult only if the change needs Android behavior beyond presentation; current code takes precedence over historical scaffold examples.

## Workflow

1. **Choose the slice.** Identify the user's screen, concrete issue, and intended
   action. For multiple requests, keep a short ordered backlog: broken interaction
   and accessibility first, hierarchy and layout next, decoration last. Implement
   one cohesive screen/component slice at a time. If no screen is named, ask which
   to start with. An audit-only request must not change application code.
2. **Inspect locally.** Read applicable repository instructions and inspect staged
   and unstaged changes without modifying the index. Preserve user work. Read the
   controlling composable, relevant tokens, and nearest test. Use supplied images
   as visual references, never as proof of current runtime behavior. Name one
   concrete layout/interaction hypothesis and a focused check before editing.
3. **Set the design direction.** Briefly state the hierarchy, density, spacing,
   color roles, typography roles, and key interaction for this slice. Default to
   a quiet, efficient calendar/task application with the existing TimeLeaf theme.
   Reuse shared tokens and components. Screen-specific exceptions must be small
   and explicit. Do not introduce a competing theme or new font dependency for
   a single screen. Ask before a brand-wide visual change or scope expansion.
4. **Implement.** Make the smallest useful Compose change and immediately run a
   focused check. Preserve navigation, selected dates, filters, recurrence,
   permissions, forms, offline indicators, and state restoration. Do not replace
   real data/actions with mock content or change data/domain contracts for polish.
5. **Inspect and iterate.** Reuse and extend the existing rendering tests for the
   touched behavior. Generate screenshots and open the relevant images with an
   image-viewing tool. Check layout, density, contrast, clipping, and affordances;
   a passing test or a nonblank image alone does not establish visual quality.
   Repair local defects and rerun the same focused check before moving on.
6. **Report.** Summarize the visual changes, tests actually run, images actually
   inspected, and remaining issues. Distinguish automated checks from manual
   device checks. Never claim emulator/device, TalkBack, or screenshot inspection
   without having performed it.

## Compose Design Rules

- Use `MaterialTheme.colorScheme`, `typography`, and existing shape/spacing
  conventions. Keep primary actions, selection, today, and error states distinct.
  Calendar colors must not be the sole indicator of ownership or status.
- Favor aligned rows, clear grouping, restrained dividers, and predictable
  navigation. Avoid marketing heroes, nested decorative cards, glass effects,
  arbitrary gradients, and excess elevation in this productivity app.
- Use existing Material icons and components. Give actionable icon-only controls
  meaningful localized content descriptions; decorative icons use `null`.
  Expose selected, checked, expanded, disabled, and error states through semantics.
- Maintain at least 48dp interactive targets, even when visual calendar cells or
  icons are smaller. Check actual hit areas and avoid overlapping targets. Dense
  month cells need an accessible path to the full day's agenda and overflow.
- Use `dp` for layout and `sp` for text. Respect font scaling, system insets, IME,
  landscape, and RTL where relevant. Do not shrink essential text to hide overflow.
  Prefer wrapping or layout changes; ellipsis is acceptable only when the full
  value is accessible through a clear detail action.
- Check normal text contrast at 4.5:1, large text at 3:1, and meaningful graphical
  controls at 3:1 in light and dark themes. Do not infer contrast from token names.
- Forms need visible labels, validation, preserved input, reachable actions above
  the keyboard, and appropriate loading/error/disabled states. Destructive actions
  need the existing confirmation or undo behavior.
- Where relevant, retain loading, empty, error/retry, offline/pending sync,
  permission-limited, and populated states. Do not hide failures for aesthetics.
- Keep state hoisted and collection lifecycle-aware using existing patterns.
  Use stable keys in lazy lists, avoid expensive work during composition, and do
  not add new animation or rendering libraries for cosmetic changes. Motion must
  respect system animation settings and never delay completing an action.

## Verification

Run commands from `android/`. Reuse the existing test class and helper methods;
do not create a separate screenshot framework. Select the smallest applicable
test method when possible; otherwise use this design suite:

```bash
./gradlew :app:testDebugUnitTest --tests 'com.timeleaf.ui.design.DesignRenderingTest' --console=plain
```

Screenshots are written under `android/app/build/reports/design/` from the
workspace root. Inspect the outputs for the changed surface, not unrelated images.
Existing tests use Robolectric native graphics at SDK 33 and qualifiers such as
`en-rUS-w360dp-h800dp-mdpi` and `en-rUS-w360dp-h800dp-night-mdpi`.
Keep `night` before `mdpi`.

For a changed surface, cover 360dp and 480dp widths, light/dark, and font scales
1.0 and 1.3 using the current test helpers. Extend missing cases only for the
touched slice. Include long titles, crowded calendar days, or relevant edge data.
Use Compose semantic assertions for actions and selected state, plus layout bounds
checks when preventing clipping or overlap. Screenshots are evidence, not a
pixel-diff regression gate unless the repository actually implements one.

For broader shared-token changes, run the complete design suite and build:

```bash
./gradlew :app:assembleDebug --console=plain
```

Run relevant lint checks when required by the task or repository gates. Report
pre-existing failures separately; never disable lint to obtain a green result.
If an emulator/device is available, verify touched navigation, keyboard/insets,
font scaling, and TalkBack behavior there. Robolectric cannot prove those device
behaviors. If tooling is unavailable, state exactly what remains unverified.

## Example Requests

- "Audit the Android calendar UI and list the highest-impact fixes without editing."
- "Polish the calendar month view: improve hierarchy and crowded-day overflow while preserving behavior."
- "Make task cards and navigation consistent with the existing theme; verify light/dark and large text."
- "Work through these Android UI problems one screen at a time: [list]."
