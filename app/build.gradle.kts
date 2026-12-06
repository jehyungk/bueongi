// Guides: https://developer.android.com/build/releases/gradle-plugin (AGP 9.5.0, JDK 17)
//         https://developer.android.com/build/migrate-to-built-in-kotlin (no kotlin-android plugin, no android.kotlinOptions)
import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
}

// v0.3 stable test signing key, kept OUTSIDE git.
// Guide: "Sign your app", https://developer.android.com/studio/publish/app-signing — "You should sign your app with the
// same certificate throughout its expected lifespan" / "The system allows the update if the certificates match" /
// "A validity period of 25 years or more is recommended" / keystore.properties loaded "before the android {} block".
val signingDir = System.getenv("PHONE_AI_SIGNING_DIR") ?: "${System.getProperty("user.home")}/.config/underline/phone-ai-signing"
val signingProps = file("$signingDir/keystore.properties")
val stableKey = Properties().apply { if (signingProps.isFile) FileInputStream(signingProps).use { load(it) } }
if (!signingProps.isFile) logger.warn("phone-ai: $signingProps not found -> built with the throwaway debug key; this APK will NOT install over 0.3/1.0")

android {
    namespace = "local.underline.phoneai"
    compileSdk = 37      // AGP 9.5 supports up to API 37; lint (GradleDependency) reported 37 as the newest, installed as platforms;android-37.0 from Google's stable channel
    defaultConfig {
        applicationId = "local.underline.phoneai"
        // API 31: on-device speech recognizer (SpeechRecognizer reference) and camera/mic privacy
        // indicators (https://developer.android.com/training/permissions/requesting) start here.
        minSdk = 31
        targetSdk = 37
        // 1.1: design pass only (colour roles, type, cards, icons, app icon); behaviour unchanged.
        versionCode = 45
        versionName = "3.9.3"
        // ML Kit Translation carries a ~16 MB native library per ABI (unzip -l of the first 0.3 build: 83 MB APK).
        // "To restrict the set of ABIs that your application supports, use abiFilters"
        // (https://developer.android.com/ndk/guides/abis). Galaxy Z Fold7 = 64-bit ARM.
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        if (signingProps.isFile) create("stableTest") {
            storeFile = file(stableKey.getProperty("storeFile"))
            storePassword = stableKey.getProperty("storePassword")
            keyAlias = stableKey.getProperty("keyAlias")
            keyPassword = stableKey.getProperty("keyPassword")
        }
    }
    buildTypes {
        getByName("debug") {
            if (signingProps.isFile) signingConfig = signingConfigs.getByName("stableTest")
            // "To enable app optimization, set isMinifyEnabled = true ... and isShrinkResources = true"
            // (https://developer.android.com/build/shrink-code). Done on this sideloaded test build to keep the APK small;
            // libraries ship their own keep rules (CameraX, ML Kit).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        // 3.1: a release build — not debuggable, shrunk, signed with the same key as the test builds so it
        // installs over them. "Sign your app", https://developer.android.com/studio/publish/app-signing: the key stays in a
        // keystore file outside the project; here it is read from ~/.config/underline/phone-ai-signing (never committed).
        getByName("release") {
            if (signingProps.isFile) signingConfig = signingConfigs.getByName("stableTest")
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Store native libraries compressed in the APK (smaller download; extracted at install).
    // JniLibsPackaging.useLegacyPackaging, https://developer.android.com/reference/tools/gradle-api/9.0/com/android/build/api/dsl/JniLibsPackaging
    packaging { jniLibs { useLegacyPackaging = true } }
    testOptions { unitTests.isIncludeAndroidResources = true }
    lint {
        // "Improve your code with lint checks"
        // (https://developer.android.com/studio/write/lint): run lint explicitly; stop on errors.
        abortOnError = true
        warningsAsErrors = false
    }
}

// v0.2: CameraX (official camera library, https://developer.android.com/jetpack/androidx/releases/camera, 1.7.0 stable)
// and androidx.activity for ComponentActivity + the RequestPermission contract (permissions guide). No other libraries.
// Test-only: JUnit 4 ("Build local tests") and org.json, because android.jar's org.json is a stub on the JVM.
val camerax = "1.7.0"
dependencies {
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.activity:activity:1.13.0")
    // v0.3 offline translation: ML Kit on-device Translation by Google (maker: Google LLC, US; not China-related).
    // Licence: ML Kit Terms of Service + Google APIs Terms (closed binary, no reverse engineering); input text stays
    // on the phone ("fully happens on-device"), usage metrics go to Google. https://developers.google.com/ml-kit/terms
    // Version 17.0.3 = the guide's line and the newest in Google's Maven (maven-metadata.xml, 2026-11-29).
    implementation("com.google.mlkit:translate:17.0.3")
    testImplementation("junit:junit:4.13.2")
    // Screen pictures without a device (no /dev/kvm for an emulator on the build machine): Robolectric (Google, MIT licence,
    // POM <license>), "Build local tests" lists it for local tests that need the Android framework. Test-only, not in the APK.
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("org.json:json:20260814")
}
