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

## Launch

Local Android execution (`gradle connectedDebugAndroidTest` / local emulator) is **UNVERIFIED** on the verifier sandbox (Linux `aarch64`, OpenJDK 21 JRE only without `javac`, no Gradle, no Android SDK, no `adb`, no `emulator`, no `/dev/kvm`, and the repo has no `gradlew` or `gradle-wrapper.jar`).

The verified execution path is GitHub Actions (`ubuntu-latest`, JDK 17 Temurin, Gradle 8.9):

1. Confirm the target branch/PR and exact head SHA. Never push commits to an author's branch.
2. Trigger `.github/workflows/emulator-qa.yml` via `workflow_dispatch` on the target branch (it also runs automatically on `push` and `pull_request` to `main`):

   ```sh
   GH="$MANUS_CONFIG_HOME/connectors/github/gh"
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

- GitHub connector authentication works and points to the expected repo:
  ```sh
  GH="$MANUS_CONFIG_HOME/connectors/github/gh"
  "$GH" auth status
  "$GH" api repos/pythonchaoyun-spz/kus-study --jq '{full_name, default_branch, permissions}'
  ```
- Confirm `headSha` on the workflow run matches the branch/PR head SHA verbatim:
  ```sh
  git ls-remote https://github.com/pythonchaoyun-spz/kus-study.git refs/heads/<branch>
  ```
- Verify the workflow's built-in gates ran and passed on that run:
  - `Emulator QA` boots API 34 `google_apis` `x86_64` `pixel_6` with `wm size 1860x2481` and `wm density 300`, runs `gradle connectedDebugAndroidTest`, then enforces:
    1. `Instrumented test pass-count gate` — every source `@Test` in `app/src/androidTest` has an executed, passing JUnit testcase (17/17 on base SHA: `CoreFlowTest` 2, `ScreenshotTest` 1, `SeededHomeScreenshotTest` 1, `SystemErrorDialogTest` 13).
    2. `Native viewport and screenshot gate` — `seeded-home.png` is a valid PNG of `1860x2481` px, and `seeded-home-window.txt` confirms `300` dpi, density `1.875`, window `992.00x1323.20` dp, matching `configuration_screen_dp` minus `system_bars_insets_px`, and `PASS`/`true` for `viewport_equivalent`, `header_overlay`, `protagonist_row`, `shelf_rows_titles_only`, `shelf_authors_absent`, `shelf_cover_heights_match`, and `bottom_gap`.
  - `Unit Tests` runs `gradle testDebugUnitTest --no-daemon` and fails if total is 0 or any test failed or was skipped.
- Note on plain `gh` vs connector wrapper: plain `/usr/bin/gh` is not logged in on the sandbox; always use `"$MANUS_CONFIG_HOME/connectors/github/gh"`.
- Note on local APK builds: **UNVERIFIED** (missing JDK 17 / `javac`, Gradle, Android SDK, `gradlew`).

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
   GH="$MANUS_CONFIG_HOME/connectors/github/gh"
   TMPD=$(mktemp -d)
   "$GH" run download <run_id> -R pythonchaoyun-spz/kus-study -n kus-study-emulator-qa-<run_number> -D "$TMPD"
   ```

2. Inspect every required artifact file directly:
   - `qa-artifacts/screenshots/seeded-home.png` — open visually; confirm actual rendered layout, Chinese headings/titles, hero book + mascot speech bubble, and 3×4 title-only shelf grid.
   - `qa-artifacts/screenshots/seeded-home-window.txt` — verify `display_real_px`, `window_bounds_px`, `screenshot_png_px` (`1860x2481`), `density_dpi`/`resource_density_dpi` (`300`), `density`/`resource_density` (`1.875`), `window_bounds_dp` (`992.00x1323.20`), insets, and every layout gate flag.
   - `qa-artifacts/screenshots/home.png` and `home.txt` (from `ScreenshotTest#homeScreenshot`) — inspect empty/initial home state if relevant.
   - `qa-artifacts/qa-pull-report.txt` — verify `adb pull /data/local/tmp/einkreader-qa/.` exit code `0`, `adb logcat -d` exit code `0`, and pulled PNG count > 0.
   - `qa-artifacts/logcat.txt` — scan for crashes, `FATAL EXCEPTION`, ANRs, or `EinkQA` errors/warnings.
   - `connected/debug/TEST-*.xml` — confirm executed/passed/failed/skipped counts match the CI gate.

3. Secondary read-only side-effect check:
   - Confirm `SeededHomeFixture.restore()` ran (check `logcat.txt` / test completion with no restore exception) and check `qa-pull-report.txt` confirms artifacts survived AGP uninstall because `Qa.outDir` is `/data/local/tmp/einkreader-qa` (shell-owned).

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
   [Verifier: verifier via Cue]
   ```

## Cleanup

- CI runner and emulator instances are ephemeral and discarded automatically after each workflow run.
- Inside the test process, `SeedBeforeActivityRule` calls `SeededHomeFixture.restore()` in `finally` to restore `library`, `sortMode`, and `reading_stats` SharedPreferences and delete generated cover files.
- After inspecting downloaded artifacts locally, remove the temporary directory (`rm -rf "$TMPD"`). Never delete GitHub Actions artifacts or caches.
- Re-verify after cleanup that the GitHub Actions run URL and artifact entry still exist (`"$GH" api repos/pythonchaoyun-spz/kus-study/actions/runs/<run_id>/artifacts --jq '.artifacts[] | {name, expired, size_in_bytes}'`).

## Helpers

none
