# Physiological architecture refactor baseline

- Repository baseline commit: `913c97e39dfeff69aa752e19fa64991239ce9eaf`
- Room baseline: schema version 5, `exportSchema = false`, destructive migration fallback enabled.
- No `app/schemas` export or sample Room database fixture was present in the workspace.
- The Gradle wrapper distribution was not cached in the writable environment. Attempts to use the default cache failed on its read-only lock file; an isolated `/tmp` cache could not download the distribution because network access is denied.
- UI regression screenshots were not captured because the app could not be built/launched in this environment.

## Legacy TFLite asset checksums

| Asset | SHA-256 |
|---|---|
| `adaptive_load_forecaster.tflite` | `95b37af078b7846ca0aa8a2176ef126f99dbb6bd92094aefa13641f78fd7e003` |
| `global_correction_layer.tflite` | `d2a6a06813ab56f746c7dad55aef8a6ccef1fb827060cd50561dd688c16ba99b` |
| `recovery_regressor.tflite` | `fbd49f8b93d34022289db633044de830d977a0f6b8af2fcfc2dee0843c50ef6a` |
| `temporal_risk_engine.tflite` | `c594fdcf2e852ea2e610cda5fd570485ebf786cf48be877464fb8fa958cbe047` |
| `trimp_neural_refiner.tflite` | `d7f459fad871fa8bda7d63373c289104504f5489a1e63e10c6dafe62771c3f70` |
| `vo2max_ensemble_refiner.tflite` | `97913a8e8835f6463838be44adf7bfce8fffc17e05ef025d209afa43cf8f7994` |

# Deterministic implementation status (2026-12-26)

Room schema is version 13. Health Connect daily HRV, resting HR, sleep intervals, steps, workout records, and background HR are ingested with source record identity and timestamps. Workout-associated distance and power observations are also persisted canonically. Workout associations reuse the canonical HRV and sleep reads, and baseline assembly deduplicates observations by profile, metric, provider, and source record. Daily analysis rows are keyed by profile, local date, timezone, channel, modality, and snapshot time. The dashboard reads persisted channel states; unsupported channels and insufficient states render as unavailable. Empty snapshots persist an explicit marker so an older load state cannot appear current.

Available-history reporting includes requested bounds, observed bounds, source categories, and day/source coverage completeness. Completeness is conservative: missing permission/sync coverage is not counted as a rest day. A verified adult Banister HR reference can be entered from Analytics; values are persisted with user-entered provenance and only applied as of their recorded time. Session-RPE remains unavailable until the user enters an actual rating through a dedicated session workflow.

VO2max, readiness, recovery-time, and injury-risk outputs remain unavailable unless an exact supported deterministic protocol supplies evidence. Sleep duration uses observed sleep-stage intervals and is stored separately from time in bed.

Missing read permissions are persisted per source as `PERMISSION_MISSING`; other granted source categories continue syncing. Sync exceptions are persisted as `SYNC_FAILED`. Daily physiological records are no longer wrapped in synthetic rest-day workouts. Historical profile snapshots are stored with demographic fingerprints and effective timestamps. Connected instrumentation tests cover fresh schema creation, v5→v13 and v6→v13 full-chain data preservation, v7→v13 workout preservation, and profile-scoped daily replacement. Verification run on 2026-12-26: `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:connectedDebugAndroidTest` passed.
