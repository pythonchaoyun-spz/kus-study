# Feature: `home-shelf` — 首頁與分頁書架

Entry point: Launching `MainActivity` with `vm.info == null` renders `LibraryHomeScreen(vm)` (`app/src/main/java/com/example/einkreader/LibraryHome.kt`).

## Sub-features

- `PROVEN` — Seeded home screen layout at native BOOX viewport (`1860x2481` px, `300dpi`, density `1.875`, `992.00x1323.20` dp): header `首頁` and `匯入 EPUB` visible without status-bar overlap; `ContinueRow` hero cover (312 dp tall, 3:4 slot) with Ginny mascot and bubble `今天也一起讀一點吧！` inside root bounds; 3×4 `ShelfGrid` (12 books) showing titles only (no author text nodes) with 205 dp covers and non-negative bottom gap.
- `PROVEN` — Empty/initial home screen smoke & screenshot (`CoreFlowTest#homeStatsVisible`, `ScreenshotTest#homeScreenshot`): verifies `首頁` and `匯入 EPUB` labels are visible and captured in `home.png`.
- `MAPPED-UNVERIFIED` — `PageBar` pagination when shelf contains more than 12 books (`GRID_PAGE_SIZE = 4 * 3 = 12` in `ShelfModel.kt`). Fixture seeds exactly 12 shelf books (1 page).
- `MAPPED-UNVERIFIED` — Reading stats dialog (`StatsDialog`): tapping Ginny mascot / bubble (`onNudgeClick = { showStats = true }`) opens the dialog; close button `關閉`.
- `MAPPED-UNVERIFIED` — Open book from `ContinueRow` or `ShelfGrid` tile tap (`vm.openBook(...)`).
- `MAPPED-UNVERIFIED` — Delete book flow: long-pressing a `BookTile` opens `DeleteBookDialog` (`《title》`, `檔案：...`, `將永久刪除此書的檔案與書庫記錄。`, buttons `刪除` / `取消`) and invokes `vm.removeBook(book)`.
- `KNOWN-BROKEN` — Header Settings gear button (`Icons.Outlined.Settings`, `contentDescription = "設定"`): in `LibraryHome.kt:129` it sets `vm.showGlobalSettings = true`, but neither `LibraryHome.kt` nor `MainActivity.kt` renders a dialog for `showGlobalSettings` on base SHA `4ce2798dbd43fad964dada30556a3213eeed91d7`. The unmounted legacy `LibraryScreen.kt:108` contains the same state write with no dialog host either.

## How to get to it (user POV)

1. Open the app (`阿酷書房`, `com.example.einkreader`).
2. Empty library displays `尚未匯入書籍，點「匯入 EPUB」開始。`.
3. With books in the library, the top row shows `首頁`, settings gear icon (`設定`), `匯入 EPUB`, and `掃描 Books`; below that is the date line, the `ContinueRow` (most recently opened book + Ginny mascot bubble), the 4-column × 3-row `ShelfGrid`, and `PageBar`.

## Driving it with Emulator QA (`emulator-qa.yml`)

- Trigger `.github/workflows/emulator-qa.yml` via `workflow_dispatch` (or `pull_request` / `push` to `main`).
- Existing tests exercising this feature:
  - `SeededHomeScreenshotTest#seededHomeScreenshot` — uses `SeedBeforeActivityRule` -> `SeededHomeFixture.seed(context)` to write 13 books (1 current: `三國演義`, 12 shelf: `西遊記`, `紅樓夢（脂本）`, `封神演義`, `老殘遊記`, `水滸傳`, `聊齋志異`, `紅樓夢（程甲）`, `史記`, `儒林外史`, `鏡花緣`, `說岳全傳`, `警世通言`) directly into `AppStore` and `reading_stats` SharedPreferences, then asserts native viewport and layout bounds and saves `seeded-home.png` + `seeded-home-window.txt`.
  - `CoreFlowTest#homeStatsVisible` — launches `MainActivity` and checks `首頁` and `匯入 EPUB` are on screen.
  - `ScreenshotTest#homeScreenshot` — captures `home.png` and `home.txt`.
- Download `kus-study-emulator-qa-<run_number>` and inspect `seeded-home.png`, `seeded-home-window.txt`, `home.png`, `home.txt`, `qa-pull-report.txt`, `logcat.txt`, and `connected/debug/TEST-*.xml`.

## Gotchas

- `SeededHomeFixture` **bypasses** Storage Access Framework (`OpenMultipleDocuments` / `OpenDocumentTree`) and EPUB parsing completely. Passing `home-shelf` never proves EPUB import works.
- `SeededHomeFixture` sets `PREF_COVER_POLICY_DONE = true` to avoid a first-run cover policy pass during rendering.
- `ginnyOnLeft` in `LibraryHome.kt` is randomized once per landing-screen entry (`rememberSaveable`), so Ginny and her speech bubble may appear on either the left or right side across runs.
- `LibraryScreen.kt` is still in the repo, but `MainActivity.kt` mounts `LibraryHomeScreen(vm)`, not `LibraryScreen(vm)`. Do not confuse strings/layouts from `LibraryScreen.kt` with the active home screen.
- Android `assert()` is a no-op on ART; tests must use `org.junit.Assert.*`.
- If testing `DeleteBookDialog` or `PageBar` in future PRs, seed >12 books or assert `AppStore` and cover files on disk after confirmation.
