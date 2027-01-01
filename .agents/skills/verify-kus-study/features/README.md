# Feature Map — 阿酷書房 (`kus-study`)

Base SHA: `4ce2798dbd43fad964dada30556a3213eeed91d7` (`main`).

Status legend:
- `PROVEN` — executed on the real Android emulator via CI `emulator-qa.yml` with inspected screenshot, JUnit XML, viewport report, pull report, and logcat bound to a specific head SHA.
- `MAPPED-UNVERIFIED` — entry point and code path mapped from source, but not yet exercised end-to-end on the Android emulator (unit tests or synthetic fixture bypasses do not upgrade this to `PROVEN`).
- `KNOWN-BROKEN` — defect directly observed in source on the base SHA or reproduced on emulator.

| Feature ID | File | Entry Point (User POV) | Summary Status |
| --- | --- | --- | --- |
| `home-shelf` | [`home-shelf.md`](home-shelf.md) | App launch (`MainActivity` -> `LibraryHomeScreen`) | `seeded-home rendering PASS` on `main` `5d1fd71` (Emulator QA #37, run `53075534902`, `2027-01-01`, BOOX 實機未驗證); `import-epub` not proven; pagination/stats/open/delete `MAPPED-UNVERIFIED`; header settings gear `KNOWN-BROKEN` |
| `import-epub` | [`import-epub.md`](import-epub.md) | `匯入 EPUB`, `掃描 Books`, `ACTION_VIEW` | All `MAPPED-UNVERIFIED` (`SeededHomeFixture` bypasses SAF) |
| `reader-core` | [`reader-core.md`](reader-core.md) | Tap a book cover -> `EinkReaderScreen` | All `MAPPED-UNVERIFIED` |
| `reader-tools` | [`reader-tools.md`](reader-tools.md) | Reader bookmark icon, `書籤清單`, `搜尋`, long-press dict/footnote | All `MAPPED-UNVERIFIED` |
| `reader-settings-tts` | [`reader-settings-tts.md`](reader-settings-tts.md) | Reader top bar gear -> `SettingsPanel`, footer speaker -> `TtsBar` / `VoicesOverlay` | All `MAPPED-UNVERIFIED` |
