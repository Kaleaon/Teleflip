# Instructions for AI Agents & Developers

Welcome to TeleFlip! This document provides guidelines and operational instructions for developers and AI agents working on this codebase.

## Development & Code Quality Guidelines

1. **Kotlin Style & Formatting**:
   - Strictly follow standard Kotlin code conventions enforced by **Ktlint**.
   - Run `./gradlew ktlintCheck` before submitting pull requests. You can run `./gradlew ktlintFormat` to automatically fix code formatting issues. That is the CI route; on the maintainer VM Gradle does not run (the daemon never accepts connections), so the local equivalent is the ktlint 1.0.1 CLI — the project gate — with `JAVA_HOME` set to the JDK 21 in `~/workspace/tools/jdk21/`:
     ```bash
     export JAVA_HOME=~/workspace/tools/jdk21/jdk-21.0.13.1+2
     java -jar ~/workspace/tools/ktlint/ktlint-1.0.1.jar app/src/main/java/...
     ```
     Do not judge a change with the 1.5.0 CLI: it flags pre-existing lines the 1.0.1 gate passes.

2. **Static Code Analysis**:
   - Code complexity and quality thresholds are configured in central Detekt file `config/detekt/detekt.yml`.
   - Run `./gradlew detekt` to perform static code analysis and inspect potential code smells. The generated HTML report is available at `app/build/reports/detekt/detekt.html`. That is the CI route; the local equivalent is the detekt 1.23.8 CLI, always with the repo config and baseline:
     ```bash
     ~/workspace/tools/detekt-cli/detekt-cli-1.23.8/bin/detekt-cli \
       --config config/detekt/detekt.yml --baseline config/detekt/baseline.xml \
       --input app/src/main/java/...
     ```

3. **Pre-Commit Framework & Secret Scanning**:
   - Commit guardrails are defined in `.pre-commit-config.yaml` to run **Gitleaks** secret scanning, standard file hygiene hooks (`check-yaml`, `end-of-file-fixer`, `trailing-whitespace`, and `check-merge-conflict`) from `pre-commit-hooks`, and the two standalone non-Gradle guardrail hooks (`verify-release-config` and `i18n-guardrails`) before running Ktlint, Detekt, and Android Lint checks. The local Gradle hooks (`ktlint`, `detekt`, `android-lint`) are the CI / dev-machine route — they do not run on the maintainer VM (see 4) — whereas `gitleaks`, `pre-commit-hooks`, `verify-release-config`, and `i18n-guardrails` all run locally without Gradle.
   - CI (`.github/workflows/ci.yml`) automatically runs the four `pre-commit-hooks` file hygiene checks (`check-yaml`, `end-of-file-fixer`, `trailing-whitespace`, and `check-merge-conflict`) along with `verify-release-config` and `i18n-guardrails` on every push and pull request.
   - Secret scanning rules and unit-test mock allowlists are configured in `.gitleaks.toml`.
   - Install the Python `pre-commit` CLI (note: the official `gitleaks` pre-commit hook requires a Go toolchain to build `gitleaks` on first run, or install the standalone `gitleaks` CLI):
     ```bash
     pip install pre-commit
     pre-commit install
     ```
   - Execute the same non-Gradle pre-commit subset that CI enforces locally — running both `verify-release-config` and `i18n-guardrails` together with the four file hygiene checks — using:
     ```bash
     SKIP=gitleaks,ktlint,detekt,android-lint pre-commit run --all-files
     ```
   - Execute secret scanning manually against the repository using:
     ```bash
     pre-commit run gitleaks --all-files
     ```
   - Execute all pre-commit hooks manually against the entire repository using:
     ```bash
     pre-commit run --all-files
     ```
   - Verify that all external GitHub Actions in `.github/workflows/` are pinned to full 40-character lowercase commit SHAs (the same check enforced by CI) before opening a pull request:
     ```bash
     unpinned=$(find .github/workflows -type f \( -name '*.yml' -o -name '*.yaml' \) | sort | xargs awk '
       BEGIN { sq = sprintf("%c", 39) }
       /^[[:space:]]*(-[[:space:]]+)?uses:[[:space:]]+/ {
         ref = $0
         sub(/\r$/, "", ref)
         sub(/^[[:space:]]*(-[[:space:]]+)?uses:[[:space:]]+/, "", ref)
         sub(/[[:space:]]+#.*$/, "", ref)
         gsub(/^[[:space:]]+|[[:space:]]+$/, "", ref)
         if ((substr(ref, 1, 1) == "\"" && substr(ref, length(ref), 1) == "\"") ||
             (substr(ref, 1, 1) == sq && substr(ref, length(ref), 1) == sq)) {
           ref = substr(ref, 2, length(ref) - 2)
         }
         if (ref ~ /^\.\//) next
         n = split(ref, parts, "@")
         if (n != 2 || parts[1] == "" || parts[1] ~ /[[:space:]]/ || length(parts[2]) != 40 || parts[2] !~ /^[0-9a-f]+$/) {
           printf "%s:%d: %s\n", FILENAME, FNR, $0
         }
       }
     ')
     if [ -n "$unpinned" ]; then
       echo "Unpinned GitHub Action reference(s) detected:"
       printf '%s\n' "$unpinned"
       exit 1
     fi
     ```

4. **Android Compilation & Verification**:
   - Verify release configuration (R8 minification guard and optional release tag version parity) locally without Gradle — this is the same shared guard script run by `.github/workflows/ci.yml` and `.github/workflows/release.yml`:
     ```bash
     # Check that minifyEnabled and shrinkResources stay disabled
     ./scripts/verify-release-config.sh

     # Also verify versionName in app/build.gradle matches a planned release tag
     ./scripts/verify-release-config.sh --tag v1.2.3
     # or via environment variable:
     RELEASE_TAG=v1.2.3 ./scripts/verify-release-config.sh
     ```
   - Verify i18n guardrails (hardcoded `LabeledInputView` `app:inputLabel`/`app:inputHint` XML attributes and `MenuOption` titles) locally without Gradle — this is the same script run by `.github/workflows/ci.yml`:
     ```bash
     python3 scripts/check_i18n_guardrails.py
     ```
     In addition, `app/build.gradle` promotes Android Lint's `HardcodedText` and `SetTextI18n` checks to errors (`abortOnError true`), so user-facing XML text/content descriptions and Kotlin `.text` assignments must use string resources (not hardcoded literals).
   - CI runs three parallel verification jobs (`static-analysis`, `lint-and-assemble`, and `unit-tests`) behind the `build-and-test` gate using these Gradle commands:
     ```bash
     ./gradlew ktlintCheck detekt
     ./gradlew lintDebug assembleDebug
     ./gradlew testDebugUnitTest
     ```
     Concurrency in `.github/workflows/ci.yml` is scoped per pull request or branch (`${{ github.workflow }}-${{ github.event.pull_request.number || github.ref }}`), automatically cancelling superseded `pull_request` runs (`cancel-in-progress: ${{ github.event_name == 'pull_request' }}`) while keeping `cancel-in-progress` disabled for `main` `push` events so `main` commits finish and report CI verdicts.
   - Local route (maintainer VM, no Gradle): pure-JUnit tests only via `~/workspace/teleflip-webview-mcp/verify/run-pure-tests.sh` (Robolectric suites run on CI, not locally). For release APKs, push a `v*.*.*` tag to trigger `.github/workflows/release.yml`, which runs `./scripts/verify-release-config.sh`, `testDebugUnitTest`, and `assembleRelease` in GitHub Actions and uploads the `teleflip-unsigned-release-apk` artifact for local signing with `apksigner` and the TeleFlip keystore (the unsigned artifact is never attached to a GitHub Release). **NO MINIFICATION — permanent (Joe, Dec 7, 2026):** R8 minification (BUILD-03) shipped in 1.1.2/1.1.3 and both builds would not launch on the Schok SC3218 (Android 8.1 Go); the plain-d8 1.1.1 packaging runs. `app/build.gradle` keeps `minifyEnabled false` (CI fails if it is ever set true) and `app/proguard-rules.pro` is deleted. Do not re-add a minify step without Joe's word. `versionName` lives in `app/build.gradle` — bump it there (along with `versionCode`) before tagging so `./scripts/verify-release-config.sh` passes tag parity.
