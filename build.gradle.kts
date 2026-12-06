// Guide followed (read 2026-11-28):
//   Android Gradle plugin release notes, https://developer.android.com/build/releases/gradle-plugin
//     "Android Gradle plugin 9.5.0 (October 2026)"; minimum Gradle 9.6.0, JDK 17, max API level 37.
//   Migrate to built-in Kotlin, https://developer.android.com/build/migrate-to-built-in-kotlin
//     "you no longer have to apply the org.jetbrains.kotlin.android (or kotlin-android) plugin" (AGP 9.0+).
// Built with Gradle 9.9.3.
plugins {
    id("com.android.application") version "9.5.0" apply false
}
