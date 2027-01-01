# Feature: `reader-settings-tts` — 閱讀設定與朗讀／廣播劇

Entry points: Inside `EinkReaderScreen(vm)` — `TopBar` `gear` opens `SettingsPanel`; footer speaker icon (`開始朗讀` / `停止朗讀`) starts/stops TTS and shows `TtsBar`.

## Sub-features

- `MAPPED-UNVERIFIED` — `SettingsPanel` (`閱讀設定`): `取消` (reverts to `initial` snapshot) vs `完成`, resettable steppers (`字體大小` 14–42 sp, `字距` 0–0.30 em, `邊距` 16–110 dp), `書寫方向` (`自動` / `直排` / `橫排`), `簡繁轉換` (`原文` / `繁體` / `簡體`), `橫排雙欄（對開）` (`單欄` / `雙欄`, disabled while effective vertical), `自動閃刷（每 N 頁）`, `書本內建 CSS` (`使用` / `忽略`), `護眼提醒` (`開` / `關`), and `還原初始設定` -> `確定還原` / `不要`.
- `MAPPED-UNVERIFIED` — Custom font slot import (`FontCard` for 宋體 / 楷體) via SAF `ActivityResultContracts.OpenDocument()` (`arrayOf("*/*")`) -> `vm.importFont(uri, kai = ...)` and `重設` -> `vm.clearFont(...)`.
- `MAPPED-UNVERIFIED` — `TtsBar` narration controls: `上一句` (`allowTtsBackward()` + `prevTts()`), `播放`/`暫停`, `下一句`, playback rate `−`/`+` (0.5x–2.0x), speaker/voice button (`角色語音：...`), `關閉`.
- `MAPPED-UNVERIFIED` — `NarrationService` foreground service (`foregroundServiceType="mediaPlayback"`) and partial wake lock (`FLAG_KEEP_SCREEN_ON` while `tts.active`, notification text `合蓋也會繼續讀完這一章`).
- `MAPPED-UNVERIFIED` — Narration modes (`純朗讀` / `廣播劇`, English books forced to `純朗讀`), `VoicesOverlay` (`角色語音（目前章節共 N 名）`), and `VoicePickerDialog` (gender/age/pitchMul `0.5–1.8`, voice picker, `試聽`, `重設`, manual lock indicator `（手動）`).

## How to get to it (user POV)

1. Open a real EPUB in `EinkReaderScreen`.
2. Tap the center area -> `gear` icon to open `SettingsPanel`.
3. Tap the footer speaker icon (`開始朗讀`) to start narration and open `TtsBar`; tap `角色語音：...` or `角色分配` (in `廣播劇` mode) to open `VoicesOverlay`.

## Driving it with Emulator QA (`emulator-qa.yml`)

Currently **no instrumented test** exercises `SettingsPanel`, font import, `TtsBar`, `NarrationService`, or `VoicesOverlay` on the Android emulator. (JVM unit tests in `ReaderRulesTest` — 36 `@Test` — cover pure TTS/rule logic only.)

To verify in a future PR:
- For `SettingsPanel`, change a setting, verify WebView re-renders and persists (and verify `取消` restores initial settings).
- For `TtsBar` / `NarrationService`, explicitly report whether the emulator has network (Edge online TTS voices) and system Chinese TTS voices installed; absent voices will show `（沒有偵測到系統中文聲音）` or `TTS 尚未就緒`.
- Note: on `main` `4ce2798...`, `app/src/stub/java/com/k2fsa/sherpa/onnx/Tts.kt` is a stub compiled into `main` source set (real sherpa-onnx/Kokoro is only on open test PR #6, not `main`).

## Gotchas

- `build-apk.yml` fetches `NotoSerifCJKtc-Regular.otf`, `TW-Kai-98_1.ttf`, and 4 OpenCC dictionary files at build time; `emulator-qa.yml` does **not** fetch those assets, so OpenCC conversion (`簡繁轉換`) and bundled serif/kai fonts may report missing assets (e.g., `缺少 OpenCC 字典（assets/opencc/*.txt），請見 README`) inside `emulator-qa.yml` debug builds unless the test or workflow provides them.
- `android.permission.INTERNET` is used for Edge online TTS voices; reading itself is offline-first and falls back to system TTS.
- `橫排雙欄（對開）` is intentionally disabled whenever `vm.effectiveVertical()` is true (including `AUTO` on vertically written books).
- `LibraryHomeScreen`'s top settings gear is **not** `SettingsPanel`; see `KNOWN-BROKEN` in [`home-shelf.md`](home-shelf.md).
- Custom font import uses SAF `OpenDocument` — testing it requires exercising or explicitly marking skipped the system document picker.
