#!/usr/bin/env bash
set -euo pipefail

REPO="${REPO:-Kaleaon/Teleflip}"
RULESET_NAME="${RULESET_NAME:-Protect main}"
MODE="apply"

# Official GitHub Actions GitHub App integration_id.
GITHUB_ACTIONS_INTEGRATION_ID=15368

usage() {
  cat <<'EOF'
Usage: scripts/configure-main-ruleset.sh [options]

Configures or verifies the GitHub Repository Ruleset and auto-merge setting for
the default branch (main) so every change is gated on the GitHub Actions
`build-and-test` status check without requiring human review approvals.

Settings applied:
  1. Repository: allow_auto_merge = true
  2. Active branch ruleset targeting ~DEFAULT_BRANCH with no bypass actors:
     - Block branch deletion (deletion)
     - Block force pushes (non_fast_forward)
     - Require a pull request before merging with 0 required approving reviews
     - Require GitHub Actions `build-and-test` status check with strict
       up-to-date branch enforcement (strict_required_status_checks_policy)

Options:
  --repo <owner/repo>     GitHub repository (default: Kaleaon/Teleflip)
  --ruleset-name <name>   Ruleset name (default: Protect main)
  --dry-run               Print API endpoints and JSON payloads without calling GitHub
  --check                 Verify live GitHub settings and rulesets via `gh api`
  -h, --help              Show this help message
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --repo)
      if [[ $# -lt 2 || -z "$2" ]]; then
        echo "ERROR: --repo requires a non-empty <owner/repo> value." >&2
        exit 1
      fi
      REPO="$2"
      shift 2
      ;;
    --repo=*)
      REPO="${1#--repo=}"
      if [[ -z "${REPO}" ]]; then
        echo "ERROR: --repo requires a non-empty <owner/repo> value." >&2
        exit 1
      fi
      shift
      ;;
    --ruleset-name)
      if [[ $# -lt 2 || -z "$2" ]]; then
        echo "ERROR: --ruleset-name requires a non-empty value." >&2
        exit 1
      fi
      RULESET_NAME="$2"
      shift 2
      ;;
    --ruleset-name=*)
      RULESET_NAME="${1#--ruleset-name=}"
      if [[ -z "${RULESET_NAME}" ]]; then
        echo "ERROR: --ruleset-name requires a non-empty value." >&2
        exit 1
      fi
      shift
      ;;
    --dry-run)
      MODE="dry-run"
      shift
      ;;
    --check)
      MODE="check"
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "ERROR: Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

require_cmd() {
  if ! command -v "$1" >/dev/null 2>&1; then
    echo "ERROR: Required command not found in PATH: $1" >&2
    exit 1
  fi
}

require_cmd python3

build_ruleset_payload() {
  RULESET_NAME="${RULESET_NAME}" \
  GITHUB_ACTIONS_INTEGRATION_ID="${GITHUB_ACTIONS_INTEGRATION_ID}" \
  python3 - <<'PY'
import json
import os

payload = {
    "name": os.environ["RULESET_NAME"],
    "target": "branch",
    "enforcement": "active",
    "bypass_actors": [],
    "conditions": {
        "ref_name": {
            "include": ["~DEFAULT_BRANCH"],
            "exclude": [],
        }
    },
    "rules": [
        {"type": "deletion"},
        {"type": "non_fast_forward"},
        {
            "type": "pull_request",
            "parameters": {
                "required_approving_review_count": 0,
                "dismiss_stale_reviews_on_push": False,
                "require_code_owner_review": False,
                "require_last_push_approval": False,
                "required_review_thread_resolution": False,
            },
        },
        {
            "type": "required_status_checks",
            "parameters": {
                "strict_required_status_checks_policy": True,
                "do_not_enforce_on_create": False,
                "required_status_checks": [
                    {
                        "context": "build-and-test",
                        "integration_id": int(os.environ["GITHUB_ACTIONS_INTEGRATION_ID"]),
                    }
                ],
            },
        },
    ],
}
print(json.dumps(payload, indent=2))
PY
}

PAYLOAD="$(build_ruleset_payload)"

if [[ "${MODE}" == "dry-run" ]]; then
  echo "# 1. Enable GitHub auto-merge"
  echo "gh api -X PATCH repos/${REPO} -f allow_auto_merge=true"
  echo
  echo "# 2. Create (or PUT to update) the active main branch ruleset"
  echo "gh api -X POST repos/${REPO}/rulesets --input - <<'JSON'"
  printf '%s\n' "${PAYLOAD}"
  echo "JSON"
  exit 0
fi

require_cmd gh

if [[ "${MODE}" == "check" ]]; then
  REPO_JSON="$(gh api "repos/${REPO}")"
  BRANCH_JSON="$(gh api "repos/${REPO}/branches/main")"
  RULESETS_LIST_JSON="$(gh api "repos/${REPO}/rulesets")"

  MATCHING_IDS="$(
    RULESETS_LIST_JSON="${RULESETS_LIST_JSON}" python3 - <<'PY'
import json
import os

rulesets = json.loads(os.environ["RULESETS_LIST_JSON"])
for rs in rulesets:
    if rs.get("target") == "branch" and rs.get("enforcement") == "active":
        print(rs["id"])
PY
  )"

  RULESET_DETAILS_JSON="[]"
  if [[ -n "${MATCHING_IDS}" ]]; then
    TMP_DETAILS="$(mktemp)"
    trap 'rm -f "${TMP_DETAILS}"' EXIT
    while IFS= read -r rs_id; do
      [[ -z "${rs_id}" ]] && continue
      gh api "repos/${REPO}/rulesets/${rs_id}" >> "${TMP_DETAILS}"
      printf '\n' >> "${TMP_DETAILS}"
    done <<< "${MATCHING_IDS}"
    RULESET_DETAILS_JSON="$(
      python3 - "${TMP_DETAILS}" <<'PY'
import json
import sys

items = []
with open(sys.argv[1], "r", encoding="utf-8") as fh:
    for line in fh:
        line = line.strip()
        if line:
            items.append(json.loads(line))
print(json.dumps(items))
PY
    )"
  fi

  REPO_JSON="${REPO_JSON}" \
  BRANCH_JSON="${BRANCH_JSON}" \
  RULESET_DETAILS_JSON="${RULESET_DETAILS_JSON}" \
  python3 - <<'PY'
import json
import os
import sys

repo = json.loads(os.environ["REPO_JSON"])
branch = json.loads(os.environ["BRANCH_JSON"])
rulesets = json.loads(os.environ["RULESET_DETAILS_JSON"])

errors = []
if not repo.get("allow_auto_merge", False):
    errors.append("Repository setting allow_auto_merge is not enabled.")

if not branch.get("protected", False):
    errors.append("Branch main reports protected: false.")

def ruleset_matches(rs):
    if rs.get("enforcement") != "active" or rs.get("target") != "branch":
        return False
    if rs.get("bypass_actors"):
        return False
    includes = rs.get("conditions", {}).get("ref_name", {}).get("include", [])
    if not any(ref in ("~DEFAULT_BRANCH", "refs/heads/main") for ref in includes):
        return False
    rules = {r.get("type"): r.get("parameters", {}) for r in rs.get("rules", [])}
    if "deletion" not in rules or "non_fast_forward" not in rules:
        return False
    pr = rules.get("pull_request")
    if pr is None or pr.get("required_approving_review_count") != 0:
        return False
    checks = rules.get("required_status_checks")
    if checks is None or not checks.get("strict_required_status_checks_policy", False):
        return False
    required = checks.get("required_status_checks", [])
    if not any(c.get("context") == "build-and-test" for c in required):
        return False
    return True

matching = [rs for rs in rulesets if ruleset_matches(rs)]
if not matching:
    errors.append(
        "No active branch ruleset on main matches all requirements "
        "(no bypass actors, deletion, non_fast_forward, pull_request with 0 approvals, "
        "strict required_status_checks for build-and-test)."
    )

if errors:
    for err in errors:
        print(f"ERROR: {err}", file=sys.stderr)
    sys.exit(1)

names = ", ".join(rs.get("name", str(rs.get("id"))) for rs in matching)
print(
    f"OK: allow_auto_merge=true, main protected=true, active matching ruleset(s): {names}"
)
PY
  exit 0
fi

echo "Enabling GitHub auto-merge on ${REPO}..."
gh api -X PATCH "repos/${REPO}" -f allow_auto_merge=true >/dev/null

EXISTING_RULESETS="$(gh api "repos/${REPO}/rulesets")"
EXISTING_ID="$(
  EXISTING_RULESETS="${EXISTING_RULESETS}" RULESET_NAME="${RULESET_NAME}" python3 - <<'PY'
import json
import os

rulesets = json.loads(os.environ["EXISTING_RULESETS"])
target_name = os.environ["RULESET_NAME"]
for rs in rulesets:
    if rs.get("name") == target_name:
        print(rs["id"])
        break
PY
)"

if [[ -n "${EXISTING_ID}" ]]; then
  echo "Updating existing ruleset '${RULESET_NAME}' (id=${EXISTING_ID}) on ${REPO}..."
  printf '%s\n' "${PAYLOAD}" | gh api -X PUT "repos/${REPO}/rulesets/${EXISTING_ID}" --input - >/dev/null
else
  echo "Creating active ruleset '${RULESET_NAME}' on ${REPO}..."
  printf '%s\n' "${PAYLOAD}" | gh api -X POST "repos/${REPO}/rulesets" --input - >/dev/null
fi

echo "Done. Run '$0 --repo ${REPO} --check' to verify the live configuration."
