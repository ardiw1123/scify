# Clean-slate Kotlin and Jetpack Compose rebuild on Gradle 9 and AGP 9

Upstream Mutify consists of seven legacy Java files coupled to `MainActivity`, XML Views, `jcenter()`, Play Core 1.8.3, AGP 4.1.1, and `targetSdk 30`, while the local workstation runs `JDK 25.0.2`. We decided to rebuild the `app` module cleanly in Kotlin with Jetpack Compose and Material 3 on Gradle 9.x and AGP 9.x (`applicationId = "io.github.ardiw1123.scify"`, `minSdk 26`, `compileSdk 36`, `targetSdk 36`), preserving git history and the upstream MIT `LICENSE` attribution while dropping all Play Store dependencies.

## Considered options

- Incremental refactor of the existing Java and XML codebase: rejected because the legacy Activity-bound architecture must be replaced anyway and upgrading AGP while keeping Java 8 Views adds migration overhead for no long-term gain.
- Keeping `minSdk 21` and `live.teekamsuthar.mutify`: rejected because Scify is a personal non-Play-Store app that should install side-by-side with Mutify, and `minSdk 26` provides uniform `NotificationChannel`, `ForegroundService`, `TileService`, and adaptive icon APIs.

## Consequences

- Builds run directly on local `JDK 25.0.2` without requiring a separate JDK 17/21 installation.
- All Play Core in-app update and Play Store review code is removed permanently.
