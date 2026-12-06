import java.util.Properties
import java.net.URI
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.StandardCopyOption
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseSigning = File(System.getProperty("user.home"), ".psi-signing/keystore.properties")

android {
    namespace = "com.bengutteridge.psi"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "com.bengutteridge.psi"
        minSdk = 29
        targetSdk = 36
        versionCode = 8
        versionName = "0.8.0"
        ndk { abiFilters += listOf("arm64-v8a") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if (releaseSigning.exists()) create("release") {
            val p = Properties().apply { releaseSigning.inputStream().use { load(it) } }
            storeFile = File(p.getProperty("storeFile"))
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("keyPassword")
        }
    }
    buildTypes {
        // Debug builds use the same key when it's present, so they install over a release build (keeping its data).
        debug { if (releaseSigning.exists()) signingConfig = signingConfigs.getByName("release") }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signed with the release key when ~/.psi-signing/keystore.properties exists (never in the repo);
            // otherwise with the local debug key, so anyone can still build and install Psi.
            signingConfig = if (releaseSigning.exists()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { jniLibs { useLegacyPackaging = true } }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview:161.0.20261118180411")
    implementation("info.guardianproject:tor-android:0.4.9.17")
    implementation("info.guardianproject:jtorctl:0.4.5.7")
    implementation("com.netzarchitekten:IPtProxy:5.9.0")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation("androidx.media3:media3-common:1.11.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.9.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.google.guava:guava:33.4.0-android")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // QR scanner: CameraX for the camera, ZXing (offline, open source) to read codes.
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("com.google.zxing:core:3.5.4")

    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")

    androidTestImplementation(platform("androidx.compose:compose-bom:2026.11.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Psi's additions to GeckoView's engine package (omni.ja): a browser.windows API for extensions (see
// engine-patch/). Applied to the merged assets, so the GeckoView library itself is untouched.
fun patchOmni(omni: File, patchDir: File) {
    if (!omni.exists()) return
    val uri = URI.create("jar:" + omni.toURI())
    FileSystems.newFileSystem(uri, mapOf("create" to "false")).use { zip ->
        patchDir.walkTopDown().filter { it.isFile }.forEach { f ->
            val target = zip.getPath("/" + f.relativeTo(patchDir).invariantSeparatorsPath)
            target.parent?.let { Files.createDirectories(it) }
            Files.copy(f.toPath(), target, StandardCopyOption.REPLACE_EXISTING)
        }
        val manifest = zip.getPath("/components/components.manifest")
        val line = "category webextension-modules psi chrome://geckoview/content/ext-psi.json"
        val text = String(Files.readAllBytes(manifest))
        if (line !in text) Files.write(manifest, (text.trimEnd() + "\n" + line + "\n").toByteArray())
    }
}

afterEvaluate {
    listOf("Debug", "Release").forEach { variant ->
        tasks.findByName("merge${variant}Assets")?.let { task ->
            task.inputs.dir(rootProject.file("engine-patch"))
            task.doLast {
                val dir = file("build/intermediates/assets/${variant.lowercase()}/merge${variant}Assets")
                patchOmni(File(dir, "omni.ja"), rootProject.file("engine-patch"))
            }
        }
    }
}
