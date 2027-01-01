# Feature: `import-epub` — 匯入 EPUB、掃描資料夾與外部開啟

Entry points: `LibraryHomeScreen` header buttons (`匯入 EPUB`, `掃描 Books`) and `MainActivity` `ACTION_VIEW` intent filter for `application/epub+zip`.

## Sub-features

- `MAPPED-UNVERIFIED` — `匯入 EPUB` button via Storage Access Framework `ActivityResultContracts.OpenMultipleDocuments()` (`arrayOf("application/epub+zip", "application/octet-stream")`) -> `vm.importUris(it)`.
- `MAPPED-UNVERIFIED` — `掃描 Books` button via Storage Access Framework `ActivityResultContracts.OpenDocumentTree()` -> `vm.scanFolder(it)`.
- `MAPPED-UNVERIFIED` — External open via `Intent.ACTION_VIEW` with MIME `application/epub+zip` (`MainActivity.handleViewIntent` -> `vm.openExternal(uri)`).
- `MAPPED-UNVERIFIED` — End-to-end `ImportPolicy` outcomes in the live UI: `Blocked` (same SHA-1), `Supersede` (same `srcKey` file name with different content, preserving progress/settings/cast), `AddNew` (different file name, including duplicate title/author editions). Note: pure JVM unit tests (`AlphaImportPolicyTest`, 7 `@Test`; `LibraryDedupTest`, 2 `@Test`) cover policy logic only, not the SAF/UI flow.
- `MAPPED-UNVERIFIED` — Background whole-book role analysis progress bar (`vm.roleProgress` / `vm.roleFraction`) shown on `LibraryHomeScreen` during import/scan.
- `MAPPED-UNVERIFIED` — Fixture check only (`CoreFlowTest#monsterEpubGenerated` verifies zip layout and Traditional text in generated `monster.epub`, but does not import it into the app UI).

## How to get to it (user POV)

1. From `首頁` (`LibraryHomeScreen`), tap `匯入 EPUB` to pick one or more `.epub` files through the Android system document picker, OR tap `掃描 Books` to pick a folder.
2. Alternatively, open an `.epub` file from a file manager and choose `阿酷書房` (`ACTION_VIEW`).
3. While importing, `處理中…` and/or role progress appear; newly imported books appear on the shelf grid.

## Driving it with Emulator QA (`emulator-qa.yml`)

Currently **no instrumented test** drives `OpenMultipleDocuments`, `OpenDocumentTree`, or `ACTION_VIEW` into `MainActivity`.

To prove this feature on emulator in a future PR:
- Either push a fixture EPUB into device storage and drive the real SAF DocumentsUI picker via UIAutomator, or send a real `ACTION_VIEW` content URI intent (clearly noting whether the SAF picker itself was exercised).
- Verify side effects via a second read-only view: `AppStore` library records, extracted cover file in `coversDir`, and re-importing the same SHA-1 triggers `Blocked` without duplicating entries.

## Gotchas

- `SeededHomeFixture` writes directly to `AppStore` and does **not** exercise SAF or `EpubRepository.importUri`. Never claim `import-epub` is verified from `SeededHomeScreenshotTest`.
- `LibraryHomeScreen` requests MIME types `application/epub+zip` and `application/octet-stream` for `OpenMultipleDocuments`.
- Alpha policy intentionally keeps different editions of the same title/author if their source file names differ (`LibraryDedup` is unwired).
- On `ACTION_VIEW`, `MainActivity` uses `launchMode="singleTop"`, so `onNewIntent` must handle subsequent opens when the app is already running.
