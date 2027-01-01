---
name: verify-kus-study
description: Verification playbook for 阿酷書房 (pythonchaoyun-spz/kus-study), an offline-first Android EPUB reader (applicationId com.example.einkreader) targeting BOOX e-ink displays (1860x2481 px, 300 dpi, 992x1323.2 dp). Use when cold-reading this repo to verify a PR, branch, or feature via the GitHub Actions Emulator QA surface and Unit Tests workflow, and to record SHA-pinned evidence without modifying app code or workflows.
---

# Verify 阿酷書房 (`pythonchaoyun-spz/kus-study`)

Base inventory SHA: `4ce2798dbd43fad964dada30556a3213eeed91d7` (`main`).
There is no `AGENTS.md` on `main` at that SHA.

Rules:
- Record repo, PR (if any), branch, and full 40-character head SHA before running checks. Any SHA change invalidates prior evidence.
- Android app evidence must come from the emulator instrumented tests / GitHub Actions artifacts (`kus-study-emulator-qa-<run_number>`). Browser screenshots and `qa/figure-harness/` (desktop Blink) cannot substitute for Android evidence.
- Never modify app code, `.github/workflows/`, or `main` during verification. Never merge PRs.
- Report skipped/bypassed entry points explicitly (for example, `SeededHomeFixture` bypasses the Storage Access Framework file picker).
- Read [`features/README.md`](features/README.md) and the relevant feature doc before verifying any feature.
- This skill is agent-agnostic: never assume a specific agent environment, connector wrapper, or absolute tool path exists. Resolve the GitHub operation route by capability in Doctor (below), record the route actually used, and never record secrets. If no available route provides a required capability, the verdict is **UNVERIFIED** and the missing capabilities are listed explicitly.

## Launch

Local Android execution (`gradle connectedDebugAndroidTest` / local emulator) is capability-dependent, not assumed: it is only usable when the current environment verifiably provides a JDK with `javac`, Gradle (the repo has no `gradlew` or `gradle-wrapper.jar`), the Android SDK, `adb`/`emulator`, and emulator virtualisation. If any of those is missing or unproven, local execution is **UNVERIFIED** in that environment; do not describe one environment's tooling as a property of the skill.

The verified execution path is GitHub Actions (`ubuntu-latest`, JDK 17 Temurin, Gradle 8.9):

1. Confirm the target branch/PR and exact head SHA. Never push commits to an author's branch.
2. Resolve `"$GH"` (or the equivalent native-tool route) in Doctor before running any command below; `"$GH"` is defined once there and used as a placeholder everywhere else in this skill. Trigger `.github/workflows/emulator-qa.yml` via `workflow_dispatch` on the target branch (it also runs automatically on `push` and `pull_request` to `main`):

   ```sh
   "$GH" workflow run emulator-qa.yml -R pythonchaoyun-spz/kus-study --ref <branch>
   ```

   Wait for the matching run whose `headSha` equals the exact target SHA:

   ```sh
   "$GH" run list -R pythonchaoyun-spz/kus-study --workflow emulator-qa.yml --branch <branch> --limit 5 \
     --json databaseId,headSha,status,conclusion,url,createdAt
   "$GH" run watch <run_id> -R pythonchaoyun-spz/kus-study --exit-status
   ```

3. For JVM unit tests (`.github/workflows/unit-tests.yml`, 110 `@Test` cases across 7 files on base SHA), trigger or inspect the run matching the exact head SHA:

   ```sh
   "$GH" workflow run unit-tests.yml -R pythonchaoyun-spz/kus-study --ref <branch>
   ```

4. For a release APK (`.github/workflows/build-apk.yml`, `push: main` and `workflow_dispatch` only — no `pull_request` trigger), note that without the `ANDROID_SIGNING_KEY_B64` secret the workflow falls back to a runner-local `ephemeral-debug` key (different certificate each run, requiring uninstall before reinstall).

## Doctor

Check preconditions before treating any run as valid evidence:

- Resolve the GitHub operation route by capability, in this order, and define `"$GH"` once here:
  1. `$GH_BIN`, if set and executable;
  2. a `gh` CLI on `PATH`, if it is already authenticated;
  3. an environment-provided GitHub connector wrapper, only when the current environment documents one (never hard-code a wrapper path from another environment);
  4. the agent's native GitHub tools, using their equivalent operations in place of the `"$GH"` shell commands below.

  ```sh
  # Route 1 or 2 (shell routes). For routes 3-4, set GH to the
  # documented wrapper, or use the native tool's equivalent calls.
  if [ -n "${GH_BIN:-}" ] && [ -x "$GH_BIN" ]; then
    GH="$GH_BIN"
  elif command -v gh >/dev/null 2>&1; then
    GH="$(command -v gh)"
  else
    GH=""  # no shell route; try route 3 or 4, else UNVERIFIED
  fi
  ```

- Before executing, verify the resolved route's capabilities and record the route actually used (for example `GH_BIN`, `PATH gh`, `connector wrapper`, or `native GitHub tool`) — never record tokens or other secrets:
  - identity: `"$GH" auth status` succeeds (or the native equivalent identifies the account);
  - repo access: `"$GH" api repos/pythonchaoyun-spz/kus-study --jq '{full_name, default_branch, permissions}'` returns this repo;
  - `workflow_dispatch`: the route can list/view `emulator-qa.yml` and `unit-tests.yml` and is authorised to dispatch them on the target branch;
  - run inspection and artifact download: the route can list/watch workflow runs and download run artifacts (for example `"$GH" run download --help` / the artifacts API, or the native equivalent).

  If a route fails verification, try the next route in order before concluding anything is missing. A route may be partial (for example read-only native tools): use it only for what it proves, and mark every step it cannot perform **UNVERIFIED**. If no available route provides a required capability, the verdict is **UNVERIFIED**; list the missing capabilities (identity, repo access, `workflow_dispatch`, run inspection, artifact download) instead of assuming a wrapper exists, and do not substitute browser screenshots for Android evidence.
- Confirm `headSha` on the workflow run matches the branch/PR head SHA verbatim:
  ```sh
  git ls-remote https://github.com/pythonchaoyun-spz/kus-study.git refs/heads/<branch>
  ```
- Verify the workflow's built-in gates ran and passed on that run:
  - `Emulator QA` boots API 34 `google_apis` `x86_64` `pixel_6` with `wm size 1860x2481` and `wm density 300`, runs `gradle connectedDebugAndroidTest`, then enforces:
    1. `Instrumented test pass-count gate` — every source `@Test` in `app/src/androidTest` has an executed, passing JUnit testcase (17/17 on base SHA: `CoreFlowTest` 2, `ScreenshotTest` 1, `SeededHomeScreenshotTest` 1, `SystemErrorDialogTest` 13).
    2. `Native viewport and screenshot gate` — `seeded-home.png` is a valid PNG of `1860x2481` px, and `seeded-home-window.txt` confirms `300` dpi, density `1.875`, window `992.00x1323.20` dp, matching `configuration_screen_dp` minus `system_bars_insets_px`, and `PASS`/`true` for `viewport_equivalent`, `header_overlay`, `protagonist_row`, `shelf_rows_titles_only`, `shelf_authors_absent`, `shelf_cover_heights_match`, and `bottom_gap`.
  - `Unit Tests` runs `gradle testDebugUnitTest --no-daemon` and fails if total is 0 or any test failed or was skipped.
- Note on local APK builds: capability-dependent like local execution above; without a verified JDK/`javac`, Gradle, and Android SDK in the current environment, local APK builds are **UNVERIFIED**.

## Drive

Automated Android UI driving runs inside `gradle connectedDebugAndroidTest` on the CI emulator using:
- Jetpack Compose UI Test (`createAndroidComposeRule<MainActivity>()`)
- Espresso (`espresso-core:3.6.1`)
- UIAutomator (`uiautomator:2.3.0`) via `Qa.kt` (waits for foreground, classifies/dismisses foreign AOSP ANR/crash dialogs via `SystemErrorDialog.kt` / `ForegroundPolicy`, waits for Compose text stability)
- `SeedBeforeActivityRule` + `SeededHomeFixture` (writes 13 public-domain catalog entries and generated grayscale covers directly into `AppStore` and `reading_stats` SharedPreferences before launching `MainActivity`)

Important: `MainActivity` renders `LibraryHomeScreen(vm)` when `vm.info == null`, and `EinkReaderScreen(vm)` otherwise. The legacy `LibraryScreen.kt` still exists in the repo but is not mounted by `MainActivity`.

## Evidence

Do **not** claim evidence exists without downloading and actually inspecting the artifact contents.

1. Download the `Emulator QA` artifact into a temporary directory:

   ```sh
   TMPD=$(mktemp -d)
   "$GH" run download <run_id> -R pythonchaoyun-spz/kus-study -n kus-study-emulator-qa-<run_number> -D "$TMPD"
   ```

2. Inspect every required artifact file directly:
   - `qa-artifacts/screenshots/seeded-home.png` — open visually; confirm actual rendered layout, Chinese headings/titles, hero book + mascot speech bubble, and 3×4 title-only shelf grid.
   - `qa-artifacts/screenshots/seeded-home-window.txt` — verify `display_real_px`, `window_bounds_px`, `screenshot_png_px` (`1860x2481`), `density_dpi`/`resource_density_dpi` (`300`), `density`/`resource_density` (`1.875`), `window_bounds_dp` (`992.00x1323.20`), insets, and every layout gate flag.
   - `qa-artifacts/screenshots/home.png` and `home.txt` (from `ScreenshotTest#homeScreenshot`) — inspect empty/initial home state if relevant.
   - `qa-artifacts/qa-pull-report.txt` — verify the `adb pull` of the device QA directory (`qaDeviceDir` in `app/build.gradle.kts`) exit code `0`, `adb logcat -d` exit code `0`, and pulled PNG count > 0.
   - `qa-artifacts/logcat.txt` — scan for crashes, `FATAL EXCEPTION`, ANRs, or `EinkQA` errors/warnings.
   - `connected/debug/TEST-*.xml` — confirm executed/passed/failed/skipped counts match the CI gate.

3. Secondary read-only side-effect check:
   - Confirm `SeededHomeFixture.restore()` ran (check `logcat.txt` / test completion with no restore exception) and check `qa-pull-report.txt` confirms artifacts survived AGP uninstall because `Qa.outDir` is the shell-owned device QA directory configured as `qaDeviceDir` in `app/build.gradle.kts`.

4. Auxiliary non-Android check (optional, not formal Android evidence):
   - `qa/figure-harness/` tests `ReaderHtml.kt` figure/caption pagination on desktop Blink (`puppeteer-core` + `@sparticuz/chromium`). It is not wired into CI and cannot replace Android emulator evidence.

5. Report format:
   ```
   Verdict: PASS / FAIL / UNVERIFIED
   Repo / PR / Head SHA:
   Feature ID / Entry point:
   Launch / Doctor:
   Action taken:
   Observed state:
   Side-effect check:
   Artifacts:
   Skipped / Unverified:
   Cleanup: done, evidence still exists
   [Verifier: <agent name>]  (optional)
   ```

## Cleanup

- CI runner and emulator instances are ephemeral and discarded automatically after each workflow run.
- Inside the test process, `SeedBeforeActivityRule` calls `SeededHomeFixture.restore()` in `finally` to restore `library`, `sortMode`, and `reading_stats` SharedPreferences and delete generated cover files.
- After inspecting downloaded artifacts locally, remove the temporary directory (`rm -rf "$TMPD"`). Never delete GitHub Actions artifacts or caches.
- Re-verify after cleanup that the GitHub Actions run URL and artifact entry still exist (`"$GH" api repos/pythonchaoyun-spz/kus-study/actions/runs/<run_id>/artifacts --jq '.artifacts[] | {name, expired, size_in_bytes}'`).

## Helpers

none
