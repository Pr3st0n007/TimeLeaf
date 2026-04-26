---
name: dependabot
description: "Configure and manage GitHub Dependabot for automated dependency updates. Generates .github/dependabot.yml with correct ecosystem detection, grouping strategies, schedules, and labels. Triggers on: configure dependabot, set up dependabot, dependabot config, automated dependency updates, dependabot.yml."
argument-hint: "[optionally describe your project's ecosystems: npm, docker, github-actions, etc.]"
---

# Dependabot Configuration

Generate a comprehensive `.github/dependabot.yml` configuration for automated dependency updates.

**Project:** `${selection}`

---

## Ecosystem Detection

Automatically detect based on project files:

| File Present | Ecosystem |
|-------------|-----------|
| `package.json` | `npm` |
| `Dockerfile`, `docker-compose.yml` | `docker` |
| `.github/workflows/*.yml` | `github-actions` |
| `requirements.txt`, `pyproject.toml` | `pip` |
| `go.mod` | `gomod` |
| `Cargo.toml` | `cargo` |
| `pom.xml` | `maven` |
| `Gemfile` | `bundler` |

---

## Standard Configuration for TimeLeaf (Next.js + Docker + GitHub Actions)

```yaml
# .github/dependabot.yml
version: 2

updates:
  # ── 1. npm (Next.js, Fastify, all Node.js packages) ──────────────────────
  - package-ecosystem: "npm"
    directory: "/"
    schedule:
      interval: "weekly"
      day: "monday"
      time: "09:00"
      timezone: "Europe/Berlin"
    open-pull-requests-limit: 10
    labels:
      - "dependencies"
      - "automated"
    commit-message:
      prefix: "chore(deps)"
    groups:
      # Group all dev tooling updates
      dev-dependencies:
        dependency-type: "development"
        update-types:
          - "minor"
          - "patch"
      # Group all testing library updates
      testing:
        patterns:
          - "@playwright/*"
          - "@testing-library/*"
          - "jest*"
          - "vitest*"
          - "@vitest/*"
      # Group non-breaking production dependency updates
      production-patch:
        dependency-type: "production"
        update-types:
          - "patch"

  # ── 2. Docker ────────────────────────────────────────────────────────────
  - package-ecosystem: "docker"
    directory: "/"
    schedule:
      interval: "weekly"
      day: "monday"
      time: "09:00"
      timezone: "Europe/Berlin"
    open-pull-requests-limit: 5
    labels:
      - "dependencies"
      - "docker"
      - "automated"
    commit-message:
      prefix: "chore(docker)"

  # ── 3. GitHub Actions ────────────────────────────────────────────────────
  - package-ecosystem: "github-actions"
    directory: "/"
    schedule:
      interval: "weekly"
      day: "monday"
      time: "09:00"
      timezone: "Europe/Berlin"
    open-pull-requests-limit: 5
    labels:
      - "dependencies"
      - "github-actions"
      - "automated"
    commit-message:
      prefix: "chore(ci)"
    groups:
      github-actions:
        patterns:
          - "*"
```

---

## Multi-Package Repository (Monorepo)

For monorepos with multiple `package.json` files:

```yaml
updates:
  - package-ecosystem: "npm"
    directory: "/frontend"
    schedule:
      interval: "weekly"
      day: "monday"
    labels: ["dependencies", "frontend"]

  - package-ecosystem: "npm"
    directory: "/backend"
    schedule:
      interval: "weekly"
      day: "monday"
    labels: ["dependencies", "backend"]
```

---

## Cooldown Periods by Ecosystem

Wait this long after a new release before Dependabot opens a PR:

| Ecosystem | Recommended Cooldown | Reason |
|-----------|---------------------|--------|
| `npm` (major) | 30 days | Allow ecosystem to stabilize |
| `npm` (minor/patch) | 5 days | Allow time for CVE disclosure |
| `docker` | 7 days | Verify base image stability |
| `github-actions` | 3 days | Fast-moving, usually safe |
| `pip` | 7 days | Validate compatibility |

> Dependabot doesn't have a native `cooldown` field. Achieve this by using `update-types` to limit to `patch` and `minor` for most packages, and creating separate manual review workflows for major version updates.

---

## PR Management Commands

Use these comments on open Dependabot PRs:

| Command | Action |
|---------|--------|
| `@dependabot rebase` | Rebase the PR onto the latest base branch |
| `@dependabot recreate` | Close and reopen the PR (useful after failed CI) |
| `@dependabot merge` | Auto-merge if all checks pass |
| `@dependabot squash and merge` | Squash-merge the PR |
| `@dependabot ignore this major version` | Ignore the current major version |
| `@dependabot ignore this minor version` | Ignore the current minor version |
| `@dependabot ignore this dependency` | Permanently ignore this dependency |

---

## Auto-Merge Workflow (Optional)

Create `.github/workflows/dependabot-auto-merge.yml` to auto-merge safe Dependabot PRs:

```yaml
name: Dependabot Auto-Merge

on: pull_request

permissions:
  contents: write
  pull-requests: write

jobs:
  auto-merge:
    runs-on: ubuntu-latest
    if: github.actor == 'dependabot[bot]'
    steps:
      - name: Get Dependabot metadata
        id: metadata
        uses: dependabot/fetch-metadata@dbb049abf0d677abbd7f7eee0375145b417fdd34 # v2.3.0
        with:
          github-token: ${{ secrets.GITHUB_TOKEN }}

      - name: Auto-merge patch and minor updates
        if: |
          steps.metadata.outputs.update-type == 'version-update:semver-patch' ||
          steps.metadata.outputs.update-type == 'version-update:semver-minor'
        run: gh pr merge --auto --squash "$PR_URL"
        env:
          PR_URL: ${{ github.event.pull_request.html_url }}
          GH_TOKEN: ${{ secrets.GITHUB_TOKEN }}
```

---

## Required GitHub Labels

Create these labels in the repository for Dependabot PRs to be categorized correctly:

```bash
gh label create "dependencies"    --color "0075ca" --description "Dependency updates"
gh label create "automated"       --color "e4e669" --description "Automated PR"
gh label create "docker"          --color "0db7ed" --description "Docker related"
gh label create "github-actions"  --color "2088ff" --description "GitHub Actions CI/CD"
```
