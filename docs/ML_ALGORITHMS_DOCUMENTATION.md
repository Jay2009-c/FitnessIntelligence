# Fitness analysis methods and model status

## Production path

The dashboard and sync worker use one shared runtime factory. Current user-facing results are descriptive load views and source observations. The six legacy TFLite assets are not loaded by the production runtime and their outputs are not shown as readiness, injury risk, recovery duration, or VO₂max estimates.

```text
Health Connect source records
  → Room workout/source records
  → quality and sufficiency checks
  → deterministic, protocol-gated calculators
  → versioned metric estimates and load state
  → Room analysis snapshot
  → dashboard
```

Every typed metric estimate carries its method/version, as-of time, input fingerprint, quality, sufficiency, evidence, and uncertainty fields. Missing inputs remain missing. Historical profile edits do not rewrite event-time profile snapshots.

## Current deterministic methods

### Heart-rate features

`HeartRateFeatureCalculator` time-weights observed samples and caps integration at 15 seconds per interval. Longer gaps remain uncovered. `HeartRateZoneCalculator` requires explicit resting and maximum heart rate parameters and reports coverage with zone durations. `HeartRateRecoveryCalculator` requires an explicit standardized recovery protocol; it does not infer HRR60 from an arbitrary workout.

### Training load

`BanisterTrimpCalculator` integrates valid heart-rate intervals and requires known resting HR, max HR, and a declared coefficient set. It returns no value when sex-specific parameters are unavailable. The compatibility `WorkoutSession` model does not yet preserve enough max-HR provenance to use legacy cached max-HR values, so the production analyzer currently marks Banister load insufficient.

`EdwardsTrimpCalculator`, `LuciaTrimpCalculator`, and `SessionRpeLoadCalculator` are separate methods. Session-RPE load requires an actual CR10 self-report. They must not be blended into one recovery-load value.

`LoadStateCalculator` provides reference ATL7, CTL28, CTL42, and TSB views with explicit zero initialization and daily EWMA time constants. They are model outputs, not direct fatigue, fitness, or readiness measurements. ACWR is descriptive only.

### VO₂ methods

ACSM workload equations return oxygen cost at a specified workload, not VO₂max. The Cooper estimator accepts only an exact 12-minute test. Uth is exposed as a population prior requiring actual RHR and independently established HRmax. No estimators are blended. No VO₂max result is currently emitted by the production session analyzer.

## Model status

The former M1–M6 cascade is retained in source/assets for comparison only. It is not instantiated by `FitnessRuntimeFactory`. Its readiness blend, injury-risk proxy, recovery feedback loop, and default-filled feature vectors are not production outputs.

No conditional ML model is enabled. A future model must declare an independent target/reference, feature schema, units, missing masks, normalization, asset hash, calibration method, and per-person/device/modality validation. It must pass held-out individual-error and uncertainty-coverage gates before production use.

## Persistence and migration

Room schema version 6 adds raw observations, session analyses, metric estimates, daily state, baselines, model metadata, and processing state. Migration 5→6 is additive and retains `local_workouts`. The app no longer uses destructive migration fallback. Existing derived fields are legacy caches and are cleared when algorithm version 2 reprocesses them.

## Limits of the current implementation

- Health Connect sync still defaults to a configurable 90-day window and does not expose all provider permission/retention limits.
- Observation/session source identity is currently coarser than the final observation contract; many Health Connect samples do not retain an independent record ID.
- Personal baseline and daily snapshot tables exist, but dashboard snapshot consumption and incremental affected-day replay are not complete.
- VO₂ residual, EPOC, recovery trajectory, adaptive state-space, and injury prediction models are intentionally absent until independent reference outcomes exist.
- Formula tests were revised where retired behavior was no longer valid. Migration tests have not yet been added, and the test suite was not run because the Gradle distribution was unavailable locally and network access was denied.
