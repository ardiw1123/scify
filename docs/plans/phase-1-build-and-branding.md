# Phase 1 Plan: Build Modernization and Branding

**Goal:** Replace the legacy AGP 4.1.1 / Java / XML build with a clean Gradle 9.3.1 + AGP 9.1.1 + Kotlin 2.3.20 + Compose project, Satoshi fonts, Scify vector icons, EN/ID resources, and Android 14 to 16 Manifest declarations.

**Read first:** [tech-stack.md](../specs/tech-stack.md) and [design-system.md](../specs/design-system.md) (icon and font sections).

## Files to change

### Delete legacy Mutify files
- Root Gradle Groovy files: `build.gradle`, `settings.gradle`
- App Gradle Groovy file: `app/build.gradle`
- Legacy Java sources: `app/src/main/java/live/**`, `app/src/test/java/live/**`, `app/src/androidTest/java/live/**`
- Legacy Play Store / funding / XML resources: `app/src/main/ic_launcher-playstore.png`, `.github/FUNDING.yml`, legacy `res/layout/**`, `res/menu/**`, `res/drawable/**`, `res/font/**`, `res/mipmap-*/**`, `res/values*/**` (except newly created Scify files)
- Preserve: git history and `LICENSE` (MIT Copyright (c) 2020 Teekam Suthar).

### Create or update build and branding files
- `gradle/wrapper/gradle-wrapper.properties`: set `distributionUrl` to `gradle-9.3.1-bin.zip`.
- `gradle/libs.versions.toml`: exact dependency catalog from [tech-stack.md](../specs/tech-stack.md).
- `settings.gradle.kts` & `build.gradle.kts`: `google()` and `mavenCentral()` only (no `jcenter()`), anchor `kotlin.plugin.compose` and `kotlin.plugin.serialization` (`apply false`) at `2.3.20` without `org.jetbrains.kotlin.android`.
- `gradle.properties`: enable `android.useAndroidX=true`, `org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8`, non-transitive R classes.
- `local.properties` (gitignored): `sdk.dir=C\:\\Users\\ardig\\AppData\\Local\\Android\\Sdk`.
- `app/build.gradle.kts`: `applicationId = "io.github.ardiw1123.scify"`, `namespace = "io.github.ardiw1123.scify"`, `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, `JavaVersion.VERSION_17` / `JvmTarget.JVM_17`, Compose enabled, R8 enabled for release with `app/proguard-rules.pro`.
- `.github/workflows/gradle.yml`: update CI workflow to JDK 25 / Gradle 9.3.1 (`testDebugUnitTest lintDebug assembleDebug`).
- `app/src/main/res/font/`: bundle official Satoshi `satoshi_regular`, `satoshi_medium`, `satoshi_bold` downloaded from Fontshare.
- Adaptive & notification icons: `ic_launcher_background.xml` (`#0B0D0C`), `ic_launcher_foreground.xml` (`#1DB954` sound-wave mute shield), `ic_launcher_monochrome.xml`, `mipmap-anydpi-v26/ic_launcher.xml` + `ic_launcher_round.xml`, and `drawable/ic_stat_scify.xml` (`#FFFFFF` 24dp silhouette).
- Localization & theme shells: `res/xml/locales_config.xml` (`en`, `id`), `res/values/strings.xml` (English default), `res/values-id/strings.xml` (Indonesian, never `values-in`), `res/values/themes.xml` (`Theme.Scify` extending `Theme.AppCompat.DayNight.NoActionBar` for Compose + `AppCompatDelegate` compatibility).
- `app/src/main/AndroidManifest.xml`: declare `ScifyApplication`, `MainActivity` (`exported=true`), `ScifyNotificationListener` (`BIND_NOTIFICATION_LISTENER_SERVICE`), `ScifyForegroundService` (`foregroundServiceType="specialUse"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`), `ScifyTileService` (`BIND_QUICK_SETTINGS_TILE`), `AppLocalesMetadataHolderService` (`autoStoreLocales=true`), `<queries>` for `com.spotify.music`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, and omit `INTERNET` and `RECEIVE_BOOT_COMPLETED`.
- Minimal stub classes (`ScifyApplication`, `MainActivity`, `ScifyNotificationListener`, `ScifyForegroundService`, `ScifyTileService`) only if needed so manifest/resource compilation succeeds at Phase 1 exit before Phases 4 and 5 fill them in.

## Steps

1. Update `gradle-wrapper.properties`, `local.properties`, `gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`, `gradle.properties`, `app/proguard-rules.pro`, and `.github/workflows/gradle.yml`.
2. Remove legacy Mutify Groovy files, Java sources, Play Store icon, `FUNDING.yml`, and legacy XML layouts/drawables/fonts.
3. Download official Fontshare Satoshi static files and place `satoshi_regular`, `satoshi_medium`, `satoshi_bold` in `app/src/main/res/font/`.
4. Author Scify adaptive launcher icons, notification icon `ic_stat_scify`, `locales_config.xml`, initial `strings.xml` (`values` and `values-id`), `themes.xml`, and `AndroidManifest.xml`.
5. Run `.\gradlew.bat tasks --console=plain` and `.\gradlew.bat compileDebugKotlin --console=plain` on JDK 25.0.2, then log results in `docs/logs/001-phase-1-build-and-branding.md` and update `docs/STATE.md`.

## Definition of Done (DoD)

1. All legacy Mutify Groovy/Java/XML/Play Core files are deleted while git history and `LICENSE` remain intact.
2. Satoshi static font files (`Regular`, `Medium`, `Bold`), Scify vector icons, `locales_config.xml`, `values/strings.xml`, `values-id/strings.xml`, and `AndroidManifest.xml` are present and valid.
3. Gradle 9.3.1 + AGP 9.1.1 + Kotlin 2.3.20 configures and compiles `:app` cleanly on `JDK 25.0.2`.
4. Handoff log `docs/logs/001-phase-1-build-and-branding.md` is written and `docs/STATE.md` is updated.

## Success Criteria

1. `.\gradlew.bat tasks --console=plain` exits `0` under `JDK 25.0.2`.
2. `.\gradlew.bat processDebugManifest compileDebugKotlin --console=plain` exits `0` with zero warnings about `org.jetbrains.kotlin.android` or `jcenter()`.
3. Merged debug manifest contains `io.github.ardiw1123.scify`, `specialUse`, `locales_config`, and `<queries>` `com.spotify.music`, with `0` references to `play:core`, `INTERNET`, or `RECEIVE_BOOT_COMPLETED`.

## Re-plan if:

- AGP `9.1.1` + Gradle `9.3.1` fails to resolve dependencies or throws a JDK `25.0.2` toolchain compatibility error.
- Official Fontshare Satoshi download fails or provides only variable fonts instead of static `Regular`/`Medium`/`Bold` faces.
