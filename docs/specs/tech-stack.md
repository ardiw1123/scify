# Tech Stack and Build Specification

Verified toolchain, dependency versions, and platform constraints for Scify. Read this before editing Gradle files, `AndroidManifest.xml`, or localized resources.

## Verified local environment

| Component | Verified state | Path or configuration note |
|---|---|---|
| Operating system | Windows 11 (PowerShell 5.1) | Workspace `d:\Project\scify` |
| Java JDK | `25.0.2` (LTS) | `C:\Program Files\Java\jdk-25.0.2` |
| Android SDK | Platforms `android-34`, `35`, `36`, `37.0` | `C:\Users\ardig\AppData\Local\Android\Sdk` (`local.properties` gitignored) |
| SDK Build Tools | `36.0.0` | Paired with AGP 9.1.1 and `compileSdk = 37` |
| Command-line Tools | `22.0` | Provides `avdmanager.bat` and `sdkmanager.bat` |
| Emulator System Image | `system-images;android-37.0;google_apis_playstore;x86_64` | Used for local E2E AVD `scify_e2e_api37` |

## Application identity and SDK targets

| Setting | Value | Rationale |
|---|---|---|
| `applicationId` | `io.github.ardiw1123.scify` | Side-by-side install alongside legacy Mutify (`live.teekamsuthar.mutify`) |
| `namespace` | `io.github.ardiw1123.scify` | Clean Kotlin package root |
| `minSdk` | `26` (Android 8.0) | Uniform `NotificationChannel`, `MediaSessionManager`, `TileService`, and adaptive icons |
| `compileSdk` | `37` | Required by Compose BOM `2026.12.00` and AndroidX `1.19+` AAR metadata (uses installed `android-37.0`) |
| `targetSdk` | `36` | Enforces Android 14 to 16 FGS, notification, and locale rules |
| Distribution | Personal APK build (non-Play-Store) | Drops Play Core; keeps git history and upstream MIT `LICENSE` |

## Verified dependency catalog (`gradle/libs.versions.toml`)

| Component | Version | Artifact / Plugin ID | Notes |
|---|---|---|---|
| Gradle Wrapper | `9.3.1` | `gradle-9.3.1-bin.zip` | Native JDK 25 support (since 9.1.0); AGP 9.1.1 default |
| Android Gradle Plugin | `9.1.1` | `com.android.application` | Built-in Kotlin enabled; supports up to API 37.0 |
| Kotlin & Compiler Plugins | `2.3.20` | `org.jetbrains.kotlin.plugin.compose`, `org.jetbrains.kotlin.plugin.serialization` | Target bytecode `JVM_17` (`JavaVersion.VERSION_17`) |
| Jetpack Compose BOM | `2026.12.00` | `androidx.compose:compose-bom` | Manages `ui`, `material3`, `ui-tooling`, `ui-test-junit4`, `ui-test-manifest` |
| Core | `1.19.1` | `androidx.core:core` | Includes KTX extensions natively since `1.19.0` |
| AppCompat | `1.8.0` | `androidx.appcompat:appcompat` | Provides `AppCompatActivity` and `AppCompatDelegate.setApplicationLocales` |
| Activity Compose | `1.13.0` | `androidx.activity:activity-compose` | Provides `enableEdgeToEdge()` and Compose integration |
| Lifecycle | `2.11.1` | `lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`, `lifecycle-service` | Lifecycle-aware `StateFlow` collection and service scope |
| Navigation Compose | `2.10.2` | `androidx.navigation:navigation-compose` | Type-safe or route-based 3-tab + onboarding navigation |
| DataStore | `1.3.0` | `androidx.datastore:datastore` | Serializer-backed persistence without Room or Protobuf codegen |
| Kotlinx Serialization | `1.13.0` | `org.jetbrains.kotlinx:kotlinx-serialization-json` | JSON codec for settings, patterns, stats, and 50-entry logs |
| Kotlinx Coroutines | `1.11.0` | `kotlinx-coroutines-android`, `kotlinx-coroutines-test` | StateFlow coordination and virtual-time debounce testing |
| Unit & Instrumented Test | `4.13.2` / `1.7.0` / `1.3.0` / `2.3.0` | `junit`, `androidx.test:runner`, `androidx.test.ext:junit`, `androidx.test.uiautomator:uiautomator` | JVM unit tests plus AVD Compose UI + UI Automator E2E |

## Toolchain rules and gotchas

1. AGP 9.1 built-in Kotlin: omit `org.jetbrains.kotlin.android` from both root and `:app` `build.gradle.kts`. Anchor Kotlin `2.3.20` at root by declaring `org.jetbrains.kotlin.plugin.compose` and `org.jetbrains.kotlin.plugin.serialization` with `apply false`, then apply both in `:app`.
2. R8 repackaging in AGP 9.1: R8 enables `-repackageclasses` by default. Keep explicit ProGuard rules for all `@Serializable` data classes and manifest-declared components (`ScifyNotificationListener`, `ScifyForegroundService`, `ScifyTileService`, `MainActivity`).
3. Per-app localization on Android 8 to 16: place English fallback strings in `app/src/main/res/values/strings.xml` and Indonesian strings in `app/src/main/res/values-id/strings.xml`. Never use `values-in`, because Android 15+ stopped mapping legacy `in` tags to `id` in `locales_config.xml`. Declare `en` and `id` in `res/xml/locales_config.xml`, inherit `MainActivity` from `AppCompatActivity`, and register `androidx.appcompat.app.AppLocalesMetadataHolderService` with `autoStoreLocales = true` for Android 8 to 12.
4. Prohibited dependencies and permissions: never add `jcenter()`, Google Play Core, Room, Hilt, KSP, `android.permission.INTERNET`, or `android.permission.RECEIVE_BOOT_COMPLETED`.
5. Font bundling: download the official Satoshi static fonts (`Regular`, `Medium`, `Bold`) from Fontshare into `app/src/main/res/font/` under the ITF Free Font License (permitted for personal/commercial apps in a private repo; never redistribute modified font files).
