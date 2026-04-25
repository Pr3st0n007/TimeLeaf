---
description: 'Shell scripting best practices and conventions for bash, sh, zsh, and other shells. Covers error handling, safety, argument parsing, and script structure.'
applyTo: '**/*.sh'
---
# Shell Scripting Best Practices

## Safety Defaults (Always First Line After Shebang)

```bash
#!/usr/bin/env bash
set -euo pipefail
```

| Option | Behavior |
|--------|----------|
| `-e` | Exit immediately on error |
| `-u` | Treat unset variables as errors |
| `-o pipefail` | Return error if any pipe command fails |

## Cleanup with Trap

Always clean up temporary resources using `trap`:

```bash
#!/usr/bin/env bash
set -euo pipefail

TMPDIR="$(mktemp -d)"
readonly TMPDIR

cleanup() {
  rm -rf "${TMPDIR}"
}
trap cleanup EXIT
```

## Temporary Files and Directories

```bash
# GOOD — secure temp files/dirs
tmp_file="$(mktemp)"
tmp_dir="$(mktemp -d)"

# BAD — predictable path, race condition, symlink attack
tmp_file="/tmp/myapp_$$"
```

## Variables

```bash
# Constants: readonly + UPPER_SNAKE_CASE
readonly MAX_RETRIES=3
readonly BASE_DIR="/opt/myapp"

# Always double-quote variable expansions
echo "Processing: ${filename}"
cp "${src}" "${dst}"

# Use ${} consistently for clarity
echo "${HOME}/.config"
```

## No eval

```bash
# BAD — code injection risk
eval "$(user_input)"
eval "${dynamic_command}"

# GOOD — use arrays for dynamic commands
declare -a cmd=("git" "commit" "-m" "${message}")
"${cmd[@]}"
```

## Use jq/yq for Structured Data (Not grep/awk)

```bash
# BAD — fragile, breaks on formatting changes
API_KEY=$(grep 'apiKey' config.json | awk -F'"' '{print $4}')

# GOOD — proper JSON parsing
API_KEY=$(jq -r '.apiKey' config.json)
ENV=$(yq '.environment.name' config.yaml)
```

## Standard Script Template

```bash
#!/usr/bin/env bash
set -euo pipefail

# ---------------------------------------------------------------------------
# Script: deploy.sh
# Description: Deploy application to target environment
# Usage: ./deploy.sh [OPTIONS] <environment>
# ---------------------------------------------------------------------------

readonly SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly SCRIPT_NAME="$(basename "${BASH_SOURCE[0]}")"

# Logging helpers
log_info()  { echo "[INFO]  $(date -u '+%Y-%m-%dT%H:%M:%SZ') ${*}"; }
log_error() { echo "[ERROR] $(date -u '+%Y-%m-%dT%H:%M:%SZ') ${*}" >&2; }

# Cleanup
TMPDIR=""
cleanup() {
  [[ -n "${TMPDIR}" ]] && rm -rf "${TMPDIR}"
}
trap cleanup EXIT

# Usage
usage() {
  cat <<EOF
Usage: ${SCRIPT_NAME} [OPTIONS] <environment>

Arguments:
  environment   Target environment (dev|staging|production)

Options:
  -h, --help    Show this help message
  -v, --verbose Enable verbose output
  --dry-run     Simulate without making changes
EOF
  exit 1
}

# Validate required tools
validate_requirements() {
  local -a required_tools=("docker" "kubectl" "jq")
  for tool in "${required_tools[@]}"; do
    if ! command -v "${tool}" &>/dev/null; then
      log_error "Required tool not found: ${tool}"
      exit 1
    fi
  done
}

# Main logic
main() {
  local environment=""
  local verbose=false
  local dry_run=false

  # Argument parsing
  while [[ $# -gt 0 ]]; do
    case "$1" in
      -h|--help)    usage ;;
      -v|--verbose) verbose=true; shift ;;
      --dry-run)    dry_run=true; shift ;;
      -*)
        log_error "Unknown option: $1"
        usage
        ;;
      *)
        environment="$1"
        shift
        ;;
    esac
  done

  if [[ -z "${environment}" ]]; then
    log_error "Environment argument is required"
    usage
  fi

  case "${environment}" in
    dev|staging|production) ;;
    *)
      log_error "Invalid environment: ${environment}"
      usage
      ;;
  esac

  validate_requirements

  TMPDIR="$(mktemp -d)"

  log_info "Starting deployment to: ${environment}"

  if "${dry_run}"; then
    log_info "DRY RUN — no changes will be made"
  fi

  # ... deployment logic here ...

  log_info "Deployment complete"
}

main "$@"
```

## Key Conventions

- Always define a `usage()` function and call it with `-h/--help`
- Parse arguments with a `while [[ $# -gt 0 ]]; do case "$1" in ...` loop
- Validate all external dependencies at startup with `validate_requirements()`
- Use `readonly` for constants and any variable that should not be changed
- Use `local` for all function-scoped variables
- Redirect error messages to stderr: `echo "..." >&2`
- Exit with non-zero on failure; exit `0` only on success
