import java.net.URI
import java.util.Base64
import java.util.concurrent.TimeUnit

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

// ---- Emulator QA evidence ---------------------------------------------------------------
// Device-side directory the instrumented tests (Qa.kt) write screenshots/diagnostics to.
// /data/local/tmp is shell-owned and is NOT removed when AGP uninstalls the app + test APK at the
// end of connectedDebugAndroidTest. The old location (the app's getExternalFilesDir) IS removed on
// uninstall and was outside every uploaded path, so PNGs never left the emulator.
val qaDeviceDir = "/data/local/tmp/einkreader-qa"
// Host-side destination. It lives under app/build/outputs/androidTest-results/, which the
// Emulator QA workflow already uploads (per failure-log.txt: "upload reports/androidTest-results").
val qaHostDirName = "outputs/androidTest-results/qa-artifacts"
// Upper bound for a single adb call so a wedged emulator cannot hang the finalizer forever.
val qaAdbTimeoutSeconds = 120L

// An optional Actions secret is decoded to this runner-only path by build-apk.yml.
// If absent, release builds use AGP's per-run debug keystore and are not upgrade-compatible.
val continuityKeystoreFile = System.getenv("ANDROID_KEYSTORE_PATH")
    ?.let(::File)
    ?.takeIf { it.isFile }

// Real sherpa-onnx native runtime AAR fetched at build time by build-apk.yml.
// When absent (e.g. JVM unit tests / emulator UI QA), src/stub/java compiles instead.
val sherpaOnnxAar = file("libs/sherpa-onnx-static-link-onnxruntime-1.13.3.aar")
val hasRealSherpaOnnx = sherpaOnnxAar.isFile

android {
    namespace = "com.example.einkreader"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.einkreader"
        minSdk = 29
        targetSdk = 35
        // Bump every build: BOOX installer needs a higher versionCode
        // (and the same signing key below) to update in place.
        versionCode = 80
        versionName = "1.80"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Single source of truth for the device output dir; read by Qa.outDir in androidTest.
        testInstrumentationRunnerArguments["qaOutDir"] = qaDeviceDir
        buildConfigField("boolean", "REAL_SHERPA_ONNX", hasRealSherpaOnnx.toString())
    }

    signingConfigs {
        if (continuityKeystoreFile != null) {
            create("continuity") {
                storeFile = continuityKeystoreFile
                storeType = "PKCS12"
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Prefer the private continuity key when configured; otherwise use this runner's
            // ephemeral debug key. Never store a keystore in the repository.
            signingConfig = if (continuityKeystoreFile != null) {
                signingConfigs.getByName("continuity")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Keep big fonts / dictionaries uncompressed so they stream fast from assets.
    androidResources { noCompress += listOf("otf", "ttf", "txt") }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

if (!hasRealSherpaOnnx) {
    android.sourceSets.getByName("main") { java.srcDir("src/stub/java") }
}

dependencies {
    if (hasRealSherpaOnnx) {
        implementation(files("libs/sherpa-onnx-static-link-onnxruntime-1.13.3.aar"))
    }
    implementation("androidx.compose.material:material-icons-extended")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jsoup:jsoup:1.18.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // JVM regression tests (GitHub Actions runs testDebugUnitTest
    // before assembling): behaviours Ku confirmed on the BOOX.
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    // Real org.json for JVM tests (Android stub throws otherwise).
    testImplementation("org.json:json:20240303")
}

// Footnote 芫荽體 fetch removed in build 65 (default serif 宋體).

// Launcher icon PNGs are stored as base64 text in app/icon-b64/ because the
// GitHub connector used to push this repo is text-only and rejects binaries
// (same approach as the dictionary assets). Decoded into res/mipmap-* here.
val decodeLauncherIcon by tasks.registering {
    val densities = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")
    val srcDir = layout.projectDirectory.dir("icon-b64").asFile
    val resDir = layout.projectDirectory.dir("src/main/res").asFile
    inputs.files(densities.map { File(srcDir, "ic_launcher-$it.png.b64") })
    outputs.files(densities.map { File(resDir, "mipmap-$it/ic_launcher.png") })
    doLast {
        for (density in densities) {
            val src = File(srcDir, "ic_launcher-$density.png.b64")
            val dest = File(resDir, "mipmap-$density/ic_launcher.png")
            dest.parentFile.mkdirs()
            dest.writeBytes(Base64.getMimeDecoder().decode(src.readText()))
        }
    }
}
tasks.named("preBuild") { dependsOn(decodeLauncherIcon) }

// ---- Emulator QA: clean before, pull after (see qaDeviceDir above) -----------------------
fun qaAdb(): String {
    val sdkRoot = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
        ?: rootProject.file("local.properties").takeIf { it.exists() }
            ?.readLines()?.firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter("sdk.dir=")
    val adb = sdkRoot?.let { File(it, "platform-tools/adb") }
    return if (adb != null && adb.canExecute()) adb.absolutePath else "adb"
}

/** Runs adb; returns (exit code, combined output). Never throws on a non-zero exit. */
fun qaRunAdb(vararg args: String): Pair<Int, String> {
    val out = File.createTempFile("qa-adb", ".txt")
    try {
        val p = ProcessBuilder(listOf(qaAdb()) + args.toList())
            .redirectErrorStream(true).redirectOutput(out).start()
        if (!p.waitFor(qaAdbTimeoutSeconds, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            return -1 to "adb ${args.joinToString(" ")} timed out after ${qaAdbTimeoutSeconds}s"
        }
        return p.exitValue() to out.readText()
    } catch (e: java.io.IOException) {
        return -1 to "could not run adb: ${e.message}"
    } finally {
        out.delete()
    }
}

val qaCleanDevice by tasks.registering {
    notCompatibleWithConfigurationCache("runs adb at execution time")
    doLast {
        // Best effort: if no device is attached the connected test task itself reports that.
        val (code, out) = qaRunAdb("shell", "rm", "-rf", qaDeviceDir)
        if (code != 0) logger.warn("qaCleanDevice: adb exit $code: $out")
        qaRunAdb("shell", "mkdir", "-p", qaDeviceDir)
    }
}

val qaPullArtifacts by tasks.registering {
    notCompatibleWithConfigurationCache("runs adb at execution time and reads task state")
    doLast {
        val dest = layout.buildDirectory.dir(qaHostDirName).get().asFile
        dest.deleteRecursively()
        dest.mkdirs()
        val report = StringBuilder()
        val (pullCode, pullOut) = qaRunAdb("pull", "$qaDeviceDir/.", dest.absolutePath)
        report.append("adb pull $qaDeviceDir -> exit $pullCode\n$pullOut\n")
        // Full logcat of the run: crashes / ANRs / "No compose hierarchies" root cause evidence.
        val (logCode, logOut) = qaRunAdb("logcat", "-d", "-v", "threadtime")
        File(dest, "logcat.txt").writeText(logOut)
        report.append("adb logcat -d -> exit $logCode (${logOut.length} chars)\n")
        val pngs = dest.walkTopDown().filter { it.isFile && it.extension == "png" }.toList()
        report.append("PNG files pulled: ${pngs.size}\n")
        pngs.forEach { report.append("  ${it.relativeTo(dest)} ${it.length()} bytes\n") }
        File(dest, "qa-pull-report.txt").writeText(report.toString())
        logger.lifecycle(report.toString())

        val testsFailed = tasks.findByName("connectedDebugAndroidTest")?.state?.failure != null
        // A green test run that produced no screenshots is a broken pipeline, never a pass.
        if (pngs.isEmpty() && !testsFailed) {
            throw GradleException(
                "Emulator QA passed but no screenshots were pulled from $qaDeviceDir - see $dest/qa-pull-report.txt"
            )
        }
    }
}

tasks.matching { it.name == "connectedDebugAndroidTest" }.configureEach {
    dependsOn(qaCleanDevice)
    finalizedBy(qaPullArtifacts)
}
