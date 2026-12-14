# 001: Build Modernization and Branding

Date: 2026-12-14
Phase: Phase 1 (Complete)

## Summary

- Replaced the legacy AGP 4.1.1 / Gradle 6.5 / Java / XML / Play Core Mutify build with Gradle `9.3.1`, AGP `9.1.1` (built-in Kotlin, no `org.jetbrains.kotlin.android`), Kotlin `2.3.20`, Compose BOM `2026.12.00`, and `.github/workflows/gradle.yml` targeting JDK 25.
- Deleted all legacy Mutify Groovy scripts, Java sources under `live.teekamsuthar.mutify`, Play Store launcher PNG, `.github/FUNDING.yml`, and legacy XML layouts, menus, drawables, fonts, mipmaps, styles, colors, dimensions, and backup rules while preserving git history and `LICENSE`.
- Bundled official Fontshare Satoshi static TTF faces (`satoshi_regular.ttf`, `satoshi_medium.ttf`, `satoshi_bold.ttf`), authored Scify adaptive launcher and status vector icons (`#0B0D0C` background, `#1DB954` shield, `#FFFFFF` `ic_stat_scify`), added `locales_config.xml` (`en`, `id`), `values/strings.xml`, `values-id/strings.xml`, `values/themes.xml` (`Theme.Scify`), `AndroidManifest.xml`, and minimal compilation stubs (`ScifyApplication`, `MainActivity`, `ScifyNotificationListener`, `ScifyForegroundService`, `ScifyTileService`).
- Plan deviation (`compileSdk 36 -> 37`): `:app:checkDebugAarMetadata` rejected `compileSdk = 36` because the `tech-stack.md` dependencies (`compose-bom:2026.12.00` Compose `1.13.1` and Material3 `1.5.0`, `androidx.core:core:1.19.1`, `androidx.navigation:navigation-compose:2.10.2`, `androidx.lifecycle:lifecycle-*-compose:2.11.1`) require `compileSdk` >= 37. Raised `compileSdk` to `37` (using installed `android-37.0`) while keeping `targetSdk = 36` and `minSdk = 26`, and synced `docs/specs/tech-stack.md` and `docs/plans/phase-4-android-platform-and-services.md`.

## Files changed

- Deleted: `build.gradle`, `settings.gradle`, `app/build.gradle`, `.github/FUNDING.yml`, `app/src/main/ic_launcher-playstore.png`, `app/src/main/java/live/**`, `app/src/test/java/live/**`, `app/src/androidTest/java/live/**`, `app/src/main/res/layout/**`, `app/src/main/res/menu/**`, `app/src/main/res/drawable/**`, `app/src/main/res/font/**`, `app/src/main/res/mipmap-hdpi/**`, `app/src/main/res/mipmap-mdpi/**`, `app/src/main/res/mipmap-xhdpi/**`, `app/src/main/res/mipmap-xxhdpi/**`, `app/src/main/res/mipmap-xxxhdpi/**`, `app/src/main/res/values-night/**`, `app/src/main/res/values/colors.xml`, `app/src/main/res/values/dimens.xml`, `app/src/main/res/values/ic_launcher_background.xml`, `app/src/main/res/values/styles.xml`, `app/src/main/res/xml/my_backup_rules.xml`
- Created: `local.properties` (gitignored), `gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`, `app/src/main/res/font/satoshi_regular.ttf`, `app/src/main/res/font/satoshi_medium.ttf`, `app/src/main/res/font/satoshi_bold.ttf`, `app/src/main/res/drawable/ic_launcher_background.xml`, `app/src/main/res/drawable/ic_launcher_foreground.xml`, `app/src/main/res/drawable/ic_launcher_monochrome.xml`, `app/src/main/res/drawable/ic_stat_scify.xml`, `app/src/main/res/xml/locales_config.xml`, `app/src/main/res/values-id/strings.xml`, `app/src/main/res/values/themes.xml`, `app/src/main/java/io/github/ardiw1123/scify/ScifyApplication.kt`, `app/src/main/java/io/github/ardiw1123/scify/MainActivity.kt`, `app/src/main/java/io/github/ardiw1123/scify/service/ScifyNotificationListener.kt`, `app/src/main/java/io/github/ardiw1123/scify/service/ScifyForegroundService.kt`, `app/src/main/java/io/github/ardiw1123/scify/service/ScifyTileService.kt`, `docs/logs/001-phase-1-build-and-branding.md`
- Modified: `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`, `gradle/wrapper/gradle-wrapper.jar`, `gradlew`, `gradlew.bat`, `app/proguard-rules.pro`, `.github/workflows/gradle.yml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/AndroidManifest.xml`, `docs/specs/tech-stack.md`, `docs/plans/phase-4-android-platform-and-services.md`, `docs/STATE.md`

## Verification

- `.\gradlew.bat --version --console=plain`: confirmed `Gradle 9.3.1` and `Launcher JVM: 25.0.2`.
- `.\gradlew.bat tasks --console=plain`: exited `0` (`BUILD SUCCESSFUL`).
- `.\gradlew.bat processDebugManifest compileDebugKotlin --console=plain`: exited `0` (`BUILD SUCCESSFUL`) with `0` warnings mentioning `org.jetbrains.kotlin.android` or `jcenter()`.
- `.\gradlew.bat assembleDebug --console=plain`: exited `0` (`BUILD SUCCESSFUL`) and produced `app/build/outputs/apk/debug/app-debug.apk`.
- `.\gradlew.bat lintDebug --console=plain`: exited `0` (`BUILD SUCCESSFUL`); `app/build/reports/lint-results-debug.txt` reported `0 errors, 19 warnings` (informational warnings only, including intentional `values-id` `LocaleFolder` and Phase 1 `UnusedResources`).
- Merged manifest `app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml`: verified `io.github.ardiw1123.scify`, `specialUse`, `locales_config`, and `com.spotify.music` in `<queries>`; `0` matches for `play:core`, `play.core`, `jcenter`, `teekamsuthar`, `mutify`, `INTERNET`, and `RECEIVE_BOOT_COMPLETED`.
- Assets and git checks: `satoshi_regular.ttf` (73,624 bytes), `satoshi_medium.ttf` (73,888 bytes), `satoshi_bold.ttf` (73,476 bytes) all have valid `00-01-00-00` TTF headers; `0` em dashes in `strings.xml` files; `values-in` absent; `LICENSE` diff empty; `local.properties` untracked/gitignored; git log preserves upstream Mutify commits.

## Next handoff

- Read `docs/plans/phase-2-domain-and-ad-detector.md` and `docs/specs/architecture.md`.
- Begin Phase 2 by writing failing unit tests (`AdClassifierTest` and `AdDetectorStateMachineTest`) under `app/src/test/java/io/github/ardiw1123/scify/domain/` before implementing `domain.clock`, `domain.model`, and `domain.detector`.
