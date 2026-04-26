---
applyTo: '.github/workflows/*.yml,.github/workflows/*.yaml'
description: 'Comprehensive guide for building robust, secure, and efficient CI/CD pipelines using GitHub Actions. Covers workflow structure, jobs, steps, secret management, caching, matrix strategies, testing, and deployment.'
---
# GitHub Actions CI/CD Best Practices

## Workflow Structure

- Use consistent, descriptive names for workflow files (e.g., `build-and-test.yml`, `deploy-prod.yml`).
- Use `concurrency` to prevent simultaneous runs for specific branches or groups.
- Define `permissions` at the workflow level for a secure default — **always start with `contents: read`**.
- Use reusable workflows (`workflow_call`) to abstract common CI/CD patterns.

```yaml
name: Build and Test

on:
  push:
    branches: [main]
  pull_request:

permissions:
  contents: read

concurrency:
  group: ${{ github.workflow }}-${{ github.ref }}
  cancel-in-progress: true
```

## Jobs

- Define jobs as distinct phases: `build`, `test`, `lint`, `security-scan`, `deploy`.
- Use `needs` to define dependencies between jobs.
- Use `outputs` to pass data between jobs.
- Set `timeout-minutes` for long-running jobs.
- Use `if` conditions for conditional execution (e.g., deploy only on `main`).

```yaml
jobs:
  build:
    runs-on: ubuntu-latest
    timeout-minutes: 15
    outputs:
      artifact_path: ${{ steps.package.outputs.path }}
    steps:
      - name: Checkout code
        uses: actions/checkout@11bd71901bbe5b1630ceea73d27597364c9af683 # v4.2.2
        with:
          fetch-depth: 1
```

## Steps and Actions — PIN TO FULL COMMIT SHA

**Always pin actions to a full commit SHA** — never use mutable tags (`@v4`, `@main`, `@latest`):

```yaml
# GOOD — immutable reference prevents supply chain attacks
uses: actions/checkout@11bd71901bbe5b1630ceea73d27597364c9af683 # v4.2.2
uses: actions/setup-node@39370e3970a6d050c480ffad4ff0ed4d3fdee5af # v4.1.0
uses: actions/cache@d4323d4df104b026a6aa633fdb11d772146be0bf # v4.2.2

# BAD — tag can be silently redirected to malicious commit
uses: actions/checkout@v4
```

## Security Best Practices

### Secret Management

- Use `${{ secrets.MY_SECRET }}` for all sensitive data — never hardcode.
- Use environment-specific secrets for deployment environments.
- Never echo environment variables containing secrets.

```yaml
jobs:
  deploy:
    environment:
      name: production
      url: https://prod.example.com
    steps:
      - name: Deploy
        env:
          PROD_API_KEY: ${{ secrets.PROD_API_KEY }}
        run: ./deploy-script.sh
```

### Least Privilege for GITHUB_TOKEN

```yaml
permissions:
  contents: read       # Always start read-only
  pull-requests: write # Only if needed
  checks: write        # Only if needed
```

### OpenID Connect (OIDC) for Cloud Authentication

Use OIDC instead of long-lived static credentials for AWS, Azure, GCP — short-lived credentials, no stored secrets.

### Dependency Review

```yaml
- name: Dependency Review
  uses: actions/dependency-review-action@3b139cfc5fae8b618d3eae3675e383bb1769c019 # v4.5.0
```

## Performance Optimization

### Caching

```yaml
- name: Cache Node.js modules
  uses: actions/cache@d4323d4df104b026a6aa633fdb11d772146be0bf # v4.2.2
  with:
    path: ~/.npm
    key: ${{ runner.os }}-node-${{ hashFiles('**/package-lock.json') }}
    restore-keys: |
      ${{ runner.os }}-node-
```

### Fast Checkout

```yaml
- uses: actions/checkout@11bd71901bbe5b1630ceea73d27597364c9af683 # v4.2.2
  with:
    fetch-depth: 1  # Shallow clone — only use fetch-depth: 0 when full history is needed
```

### Matrix Strategy

```yaml
strategy:
  fail-fast: false
  matrix:
    node-version: [18.x, 20.x]
    os: [ubuntu-latest]
```

## Comprehensive Testing in CI/CD

### Service Containers for Integration Tests

```yaml
services:
  postgres:
    image: postgres:16-alpine
    env:
      POSTGRES_PASSWORD: postgres
      POSTGRES_DB: testdb
    ports:
      - 5432:5432
    options: >-
      --health-cmd pg_isready
      --health-interval 10s
      --health-timeout 5s
      --health-retries 5
```

### Test Reporting

- Upload test reports as artifacts for historical analysis.
- Use test reporter actions for inline PR feedback.

```yaml
- name: Upload test results
  uses: actions/upload-artifact@4cec3d8aa04e39d1a68397de0c4cd6fb9dce8ec1 # v4.6.1
  if: always()
  with:
    name: test-results
    path: coverage/
    retention-days: 30
```

## Deployment

```yaml
deploy-production:
  needs: [build, test]
  runs-on: ubuntu-latest
  environment:
    name: production
  if: github.ref == 'refs/heads/main'
  steps:
    - name: Deploy to production
      run: echo "Deploy step"
```

- Use `environment` protection rules with required reviewers for production.
- Always have a tested rollback strategy.
- Implement post-deployment health checks.

## Review Checklist

- [ ] Actions pinned to full commit SHA with version comment
- [ ] `permissions` explicitly defined (`contents: read` as baseline)
- [ ] Secrets only via `${{ secrets.* }}`
- [ ] `actions/cache` configured for dependencies with `hashFiles` key
- [ ] `fetch-depth: 1` for checkout unless full history needed
- [ ] `timeout-minutes` set for all jobs
- [ ] Test reports uploaded as artifacts
- [ ] Service containers for integration tests
- [ ] Production deployments require manual approval via `environment`
- [ ] `concurrency` configured to cancel outdated runs
