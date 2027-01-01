# 阿酷書房 / kus-study

An offline-first EPUB reader for BOOX and other Android e-ink devices, built with Kotlin and Jetpack Compose. Reading uses the Storage Access Framework; the application ID remains `com.example.einkreader` for installation continuity.

## Build

The GitHub Actions workflows provide unit tests, emulator screenshot QA, and a release APK artifact. They fetch the app's font and OpenCC dictionary assets at build time so those files are not stored in this repository.

The bundled CJK faces (`NotoSerifCJKtc-Regular.otf` for 思源宋體, `TW-Kai-98_1.ttf` for 全字庫正楷體) and the OpenCC dictionaries are therefore absent from a plain checkout — `app/src/main/assets/fonts/` only holds a `.gitkeep`. Fetch them locally with:

```sh
scripts/fetch-assets.sh
```

Without them the app still builds and runs: the reader omits those `@font-face` rules and falls back through the CSS serif stack, the settings panel labels the affected slot as 系統字型, and the native (Compose) surfaces use `FontFamily.Serif` (Noto Serif CJK) rather than the device default UI font.

With JDK 17 and Gradle 8.9 installed, run:

```sh
gradle testDebugUnitTest --no-daemon
gradle assembleRelease --no-daemon
```

The release APK is written to `app/build/outputs/apk/release/app-release.apk`. Builds use the configured signing key when available; otherwise Android Gradle Plugin creates a runner-local debug key. That fallback changes the certificate between fresh runners, so an APK built that way requires uninstalling the previous app before installing it.

## E-ink QA

The emulator QA workflow seeds a synthetic home screen, runs instrumented tests at 1860×2481 pixels and 300 dpi (992×1323.2 dp equivalent), and stores the screenshot and diagnostics as a workflow artifact. Screenshots and test books are not committed to the repository.

## Credits

See [CREDITS.md](CREDITS.md) for artwork attribution.
