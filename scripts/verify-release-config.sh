#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
GRADLE_FILE="${GRADLE_FILE:-${REPO_ROOT}/app/build.gradle}"
RELEASE_TAG_INPUT="${RELEASE_TAG:-}"
TAG_FLAG_SET=0

usage() {
  cat <<'EOF'
Usage: scripts/verify-release-config.sh [--tag <tag>] [--gradle-file <path>] [tag]

Validates app/build.gradle release configuration without requiring Gradle:
  1. Ensures minifyEnabled and shrinkResources are never enabled (permanent
     Schok SC3218 / Android 8.1 Go no-minification policy).
  2. When a release tag is supplied via --tag, positional argument, or the
     RELEASE_TAG environment variable, strips one leading 'v' and verifies an
     exact match against versionName in app/build.gradle.

Options:
  --tag <tag>           Release tag to verify against versionName (e.g. v1.2.3)
  --gradle-file <path>  Path to app/build.gradle (default: app/build.gradle)
  -h, --help            Show this help message
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag)
      if [[ $# -lt 2 ]]; then
        echo "ERROR: --tag requires a non-empty value." >&2
        exit 1
      fi
      RELEASE_TAG_INPUT="$2"
      TAG_FLAG_SET=1
      shift 2
      ;;
    --tag=*)
      RELEASE_TAG_INPUT="${1#--tag=}"
      TAG_FLAG_SET=1
      shift
      ;;
    --gradle-file)
      if [[ $# -lt 2 ]]; then
        echo "ERROR: --gradle-file requires a path." >&2
        exit 1
      fi
      GRADLE_FILE="$2"
      shift 2
      ;;
    --gradle-file=*)
      GRADLE_FILE="${1#--gradle-file=}"
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    -*)
      echo "ERROR: Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
    *)
      if [[ "${TAG_FLAG_SET}" -eq 1 ]]; then
        echo "ERROR: Unexpected extra argument: $1" >&2
        usage >&2
        exit 1
      fi
      RELEASE_TAG_INPUT="$1"
      TAG_FLAG_SET=1
      shift
      ;;
  esac
done

if [[ "${TAG_FLAG_SET}" -eq 1 && -z "${RELEASE_TAG_INPUT}" ]]; then
  echo "ERROR: Release tag cannot be empty." >&2
  exit 1
fi

if [[ ! -f "${GRADLE_FILE}" ]]; then
  echo "ERROR: Gradle build file not found: ${GRADLE_FILE}" >&2
  exit 1
fi

# Strip Groovy // line comments and /* ... */ block comments while preserving
# line numbers and string literals (so URLs like https://... stay intact).
# Outputs "<line_number>\t<uncommented_code>" for each line.
strip_groovy_comments() {
  awk '
    BEGIN {
      in_block = 0
    }
    {
      line = $0
      n = length(line)
      out = ""
      in_single = 0
      in_double = 0
      i = 1
      while (i <= n) {
        c = substr(line, i, 1)
        nxt = (i < n) ? substr(line, i + 1, 1) : ""

        if (in_block) {
          if (c == "*" && nxt == "/") {
            in_block = 0
            out = out " "
            i += 2
          } else {
            i += 1
          }
          continue
        }

        if (in_single) {
          out = out c
          if (c == "\\" && i < n) {
            out = out nxt
            i += 2
          } else {
            if (c == "\047") {
              in_single = 0
            }
            i += 1
          }
          continue
        }

        if (in_double) {
          out = out c
          if (c == "\\" && i < n) {
            out = out nxt
            i += 2
          } else {
            if (c == "\"") {
              in_double = 0
            }
            i += 1
          }
          continue
        }

        if (c == "/" && nxt == "/") {
          break
        }
        if (c == "/" && nxt == "*") {
          in_block = 1
          i += 2
          continue
        }
        if (c == "\047") {
          in_single = 1
          out = out c
          i += 1
          continue
        }
        if (c == "\"") {
          in_double = 1
          out = out c
          i += 1
          continue
        }

        out = out c
        i += 1
      }
      printf "%d\t%s\n", NR, out
    }
  ' "${GRADLE_FILE}"
}

STRIPPED_CONTENT="$(strip_groovy_comments)"

# 1. Enforce permanent no-minification / no-resource-shrinking rule.
MINIFY_VIOLATIONS="$(
  printf '%s\n' "${STRIPPED_CONTENT}" | awk -F '\t' '
    {
      lineno = $1
      code = substr($0, length(lineno) + 2)
      if (code ~ /(^|[^[:alnum:]_])(minifyEnabled|shrinkResources)[[:space:]]*(=[[:space:]]*)?true([^[:alnum:]_]|$)/) {
        sub(/^[[:space:]]+/, "", code)
        sub(/[[:space:]]+$/, "", code)
        printf "  line %s: %s\n", lineno, code
      }
    }
  '
)"

if [[ -n "${MINIFY_VIOLATIONS}" ]]; then
  {
    echo "ERROR: R8 minification or resource shrinking is enabled in ${GRADLE_FILE}."
    echo "  Expected: minifyEnabled false (and shrinkResources disabled / not set to true)"
    echo "  Found:"
    printf '%s\n' "${MINIFY_VIOLATIONS}"
    echo "  Policy: R8 minification was removed permanently (Joe, Dec 7 2026) because 1.1.2/1.1.3 builds failed to launch on the Schok SC3218 (Android 8.1 Go). Keep minifyEnabled false."
  } >&2
  exit 1
fi

# 2. If a release tag is provided, verify exact versionName parity after stripping one leading 'v'.
if [[ -n "${RELEASE_TAG_INPUT}" ]]; then
  EXPECTED_VERSION="${RELEASE_TAG_INPUT#v}"

  FOUND_VERSION="$(
    printf '%s\n' "${STRIPPED_CONTENT}" | awk -F '\t' '
      {
        lineno = $1
        code = substr($0, length(lineno) + 2)
        if (match(code, /(^|[^[:alnum:]_])versionName[[:space:]]*(=[[:space:]]*)?("[^"]*"|\047[^\047]*\047)/)) {
          seg = substr(code, RSTART, RLENGTH)
          if (match(seg, /"[^"]*"|\047[^\047]*\047/)) {
            print substr(seg, RSTART + 1, RLENGTH - 2)
            exit
          }
        }
      }
    '
  )"

  if [[ -z "${FOUND_VERSION}" ]]; then
    {
      echo "ERROR: Could not find an uncommented versionName declaration in ${GRADLE_FILE}."
      echo "  Expected: versionName \"${EXPECTED_VERSION}\" (from release tag '${RELEASE_TAG_INPUT}')"
      echo "  Found:    <missing>"
      echo "  Policy: Release tags must match versionName in app/build.gradle, and R8 minification must remain permanently disabled for Schok SC3218 (Android 8.1 Go) compatibility."
    } >&2
    exit 1
  fi

  if [[ "${FOUND_VERSION}" != "${EXPECTED_VERSION}" ]]; then
    {
      echo "ERROR: Release tag version mismatch in ${GRADLE_FILE}."
      echo "  Expected: ${EXPECTED_VERSION} (from release tag '${RELEASE_TAG_INPUT}')"
      echo "  Found:    ${FOUND_VERSION}"
      echo "  Policy: Release tags must match versionName in app/build.gradle, and R8 minification must remain permanently disabled for Schok SC3218 (Android 8.1 Go) compatibility."
    } >&2
    exit 1
  fi

  echo "Release config OK: minification disabled and versionName '${FOUND_VERSION}' matches tag '${RELEASE_TAG_INPUT}'."
else
  echo "Release config OK: minifyEnabled and shrinkResources are disabled in ${GRADLE_FILE}."
fi
