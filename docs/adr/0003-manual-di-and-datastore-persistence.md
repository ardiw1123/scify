# Manual dependency injection and DataStore-only local persistence

Scify runs 100% offline and persists only user settings, custom ad patterns, rolling 7-day plus all-time **Mute Statistics**, and a bounded 50-entry diagnostic ring buffer. We decided to use Jetpack DataStore with `kotlinx.serialization` for all local persistence and Manual DI through a single `ScifyAppContainer` in `Application`, instead of introducing Room and Hilt with KSP.

## Considered options

- Room database plus Preferences DataStore plus Hilt DI: rejected because annotation processing / KSP adds build latency and version-coupling risk on AGP 9 and JDK 25 without providing relational query value for a 50-item ring buffer and small daily counters.
- Room database with Manual DI: rejected because a single serialization-backed DataStore layer already handles bounded logs and 7-day buckets atomically with fewer moving parts.

## Consequences

- Instrumented E2E tests can swap real dependencies (such as the Spotify signal source or clock) directly through `ScifyAppContainer` without test-only annotation-processor scaffolding.
- If future versions store unbounded historical logs or complex queries, persistence can migrate to Room behind repository interfaces.
