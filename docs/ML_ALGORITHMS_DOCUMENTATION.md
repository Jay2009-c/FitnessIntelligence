# Machine Learning Algorithms & Physiological Inference Engine Documentation

## Executive Summary

**Fitness Analyzer** implements a state-of-the-art **Hybrid Physiology-First Machine Learning Pipeline**. The system pairs classic mathematical models of exercise physiology (Banister Impulse Response, Karvonen HR Reserve, ACSM/Cooper/Friend VO2Max formulations, Mortons Recovery curves, and Exponential Moving Average CTL/ATL/TSB models) with a **6-Model TensorFlow Lite Deep Learning Ensemble**.

The architecture ensures that all inferences are mathematically bounded, physiologically grounded, and deterministic when sensor data is sparse or malformed, while leveraging deep neural networks to extract non-linear multi-day relationships between acute training stress, autonomic recovery, circadian alignment, and injury risk.

---

## Architecture Topology & Execution Pipeline

The execution flow follows a multi-stage sequential cascade. Primary inferences from single-session refiners (M1, M2) feed into recovery regression (M3), which then flows alongside temporal sequence networks (M4, M5) into a master meta-learning correction layer (M6).

```mermaid
graph TD
    A["Raw Wearable Data (HR Time-Series, GPS, Steps, Sleep, HRV)"] --> B["Deterministic Physics Pre-Processor"]
    B --> C["Model 1: TRIMP Neural Refiner (M1)"]
    B --> D["Model 2: VO2Max Ensemble Refiner (M2)"]
    C --> E["Model 3: Recovery Regressor (M3)"]
    B --> F["Model 4: Temporal Risk Engine (M4) - 21x7 Sequence"]
    B --> G["Model 5: Adaptive Load Forecaster (M5) - 21x6 Sequence"]
    C --> H["Model 6: Global Correction Layer (M6)"]
    D --> H
    E --> H
    F --> H
    G --> H
    B --> H
    H --> I["Convex Blending & Physics Safety Clamping"]
    I --> J["Final User Metrics: Readiness, Risk, Recovery Hours, VO2Max"]
```

---

## 1. Deterministic Physics Pre-Processor (Feature Engineering)

Before data is passed to the neural networks, raw sensor data is transformed into standardized physiological features using established algorithms:

### 1.1 Banister Training Impulse (TRIMP)
Quantifies physiological training load based on heart rate reserve and duration.
$$\text{TRIMP} = \sum_{t} \Delta t \cdot \text{HRR}(t) \cdot y \cdot e^{b \cdot \text{HRR}(t)}$$
Where:
- $\text{HRR}(t) = \frac{\text{HR}(t) - \text{HR}_{\text{rest}}}{\text{HR}_{\text{max}} - \text{HR}_{\text{rest}}}$ (Heart Rate Reserve fraction)
- $y = 0.64$ for males, $0.86$ for females (weighting factor for lactate accumulation)
- $b = 1.92$ for males, $1.67$ for females (exponential exponent constant)
- $\Delta t$: time interval in minutes between consecutive HR samples

### 1.2 HR Zone Distribution (Edwards & Lucia TRIMP)
Five intensity zones are derived from Heart Rate Reserve:
- **Zone 1 (Recovery):** $50\% - 60\% \text{ HRR}$
- **Zone 2 (Aerobic):** $60\% - 70\% \text{ HRR}$
- **Zone 3 (Tempo):** $70\% - 80\% \text{ HRR}$
- **Zone 4 (Threshold):** $80\% - 90\% \text{ HRR}$
- **Zone 5 (Anaerobic):** $90\% - 100\% \text{ HRR}$

Formulas:
$$\text{TRIMP}_{\text{Edwards}} = 1 \cdot Z_1 + 2 \cdot Z_2 + 3 \cdot Z_3 + 4 \cdot Z_4 + 5 \cdot Z_5$$
$$\text{TRIMP}_{\text{Lucia}} = 1 \cdot Z_1 + 2 \cdot (Z_2 + Z_3) + 3 \cdot (Z_4 + Z_5)$$

### 1.3 Submaximal VO2Max Multi-Model Calculation
- **Uth Ratio Method:** $\text{VO2}_{\text{Uth}} = 15.3 \times \frac{\text{HR}_{\text{max}}}{\text{HR}_{\text{rest}}}$
- **Cooper 12-Minute Equivalent:** $\text{VO2}_{\text{Cooper}} = \frac{D_{12} - 504.9}{44.73}$ where $D_{12} = \text{Distance} \cdot \left(\frac{720}{\text{duration}}\right)^{0.94}$
- **Friend Submaximal Equation:** $\text{VO2}_{\text{Friend}} = 3.5 + \frac{\text{MetabolicDemand} - 3.5}{\text{HRR}}$
- **ACSM Metabolic Equations:**
  - Running: $\text{VO2} = 3.5 + 0.2 \cdot \text{Speed}_{\text{mpm}} + 0.9 \cdot \text{Speed}_{\text{mpm}} \cdot \text{Grade}_{\text{fraction}}$
  - Cycling: $\text{VO2} = 7.0 + 10.8 \cdot \frac{\text{Power}_{\text{Watts}}}{\text{Weight}_{\text{kg}}}$

### 1.4 Aerobic Decoupling ($P_a:\text{HR}$ Drift)
Measures cardiac fatigue during constant-pace efforts by comparing Efficiency Factor ($\text{EF} = \text{Speed} / \text{HR}$) across workout halves:
$$\text{Decoupling (\%)} = \frac{\text{EF}_{\text{First Half}} - \text{EF}_{\text{Second Half}}}{\text{EF}_{\text{First Half}}} \times 100$$

### 1.5 Banister Impulse-Response Fitness-Fatigue Model
Updates daily fitness parameters using Exponential Moving Averages (EMA):
- **Chronic Training Load ($\text{CTL}_{42}$, Fitness):** $\text{CTL}_d = \text{CTL}_{d-1} + \frac{\text{TRIMP}_d - \text{CTL}_{d-1}}{42}$
- **Medium-Term CTL ($\text{CTL}_{28}$):** $\text{CTL28}_d = \text{CTL28}_{d-1} + \frac{\text{TRIMP}_d - \text{CTL28}_{d-1}}{28}$
- **Acute Training Load ($\text{ATL}$, Fatigue):** $\text{ATL}_d = \text{ATL}_{d-1} + \frac{\text{TRIMP}_d - \text{ATL}_{d-1}}{7}$
- **Training Stress Balance ($\text{TSB}$, Freshness):** $\text{TSB} = \text{CTL}_{42} - \text{ATL}$
- **Acute:Chronic Workload Ratio ($\text{ACWR}$):** $\text{ACWR} = \frac{\text{ATL}}{\text{CTL}_{28}}$

### 1.6 Algorithmic Baseline Readiness
$$\text{Readiness}_{\text{algo}} = \text{Clamp}_{0}^{100}\Big(65 + \text{TSB}_{\text{comp}} - \text{ACWR}_{\text{penalty}} - \text{Rec}_{\text{penalty}} - \text{Acute}_{\text{penalty}} + \text{Sleep}_{\text{bonus}} + \text{HRV}_{\text{bonus}}\Big)$$
Where:
- $\text{TSB}_{\text{comp}} = \text{Clamp}_{0}^{1}\left(\frac{\text{TSB} + 25}{50}\right) \times 35$
- $\text{ACWR}_{\text{penalty}} = \text{Clamp}_{0}^{25}(|1 - \text{ACWR}| \times 18)$
- $\text{Rec}_{\text{penalty}} = \text{Clamp}_{0}^{30}(\text{RemainingRecoveryHours} \times 0.55)$
- $\text{Sleep}_{\text{bonus}} = (\text{SleepQuality} - 5) \times 2.5$
- $\text{HRV}_{\text{bonus}} = \text{Clamp}_{-15}^{10}((\text{HRV}_{\text{ratio}} - 1) \times 20)$

---

## 2. Deep Learning / TFLite Ensemble Specifications

All 6 TFLite models reside in `app/src/main/assets/`. Preprocessing uses Feature Scalers loaded from `.scaler.json` files performing Z-score standardization:
$$z = \text{Clamp}_{-8}^{8}\left(\frac{x - \mu}{\sigma}\right)$$

```
┌────────────────────────────────────────────────────────────────────────────────┐
│ MODEL SUMMARY                                                                  │
├───────┬───────────────────────────────┬───────────────────┬────────────────────┤
│ ID    │ Model Asset Name              │ Input Tensor      │ Output Tensor      │
├───────┼───────────────────────────────┼───────────────────┼────────────────────┤
│ M1    │ trimp_neural_refiner.tflite   │ [1, 6] (Float32)  │ [1, 1] (Float32)   │
│ M2    │ vo2max_ensemble_refiner.tflite│ [1, 8] (Float32)  │ [1, 1] (Float32)   │
│ M3    │ recovery_regressor.tflite     │ [1, 7] (Float32)  │ [1, 1] (Float32)   │
│ M4    │ temporal_risk_engine.tflite   │ [1, 21, 7]        │ [1, 1] (Float32)   │
│ M5    │ adaptive_load_forecaster.tflite│ [1, 21, 6]        │ [1, 3] (Float32)   │
│ M6    │ global_correction_layer.tflite│ [1, 24] (Float32) │ [1, 1] (Float32)   │
└───────┴───────────────────────────────┴───────────────────┴────────────────────┘
```

---

### 2.1 Model 1: TRIMP Neural Refiner (`trimp_neural_refiner.tflite`)

* **Purpose:** Refines raw Banister TRIMP by evaluating autonomic stress, thermal impact, cardiac drift, and sleep debt.
* **Input Vector (6 features):**

| Feature Name | Scale / Range | Scaler Mean ($\mu$) | Scaler Std ($\sigma$) | Description |
| :--- | :--- | :--- | :--- | :--- |
| `raw_trimp` | $[0, 600]$ | 429.5098 | 138.9438 | Unrefined Banister TRIMP score |
| `hrv_delta` | $[0.25, 2.0]$ | 0.7676 | 0.0802 | RMSSD / 28-day baseline ratio |
| `thermal_stress`| $[0.0, 1.0]$ | 0.2944 | 0.2569 | Normalized heat index $(H - 15)/20$ |
| `cardiac_drift` | $[0.75, 1.50]$| 1.1198 | 0.0380 | Drift factor ratio ($1 + \text{drift}\%/100$) |
| `intensity_ratio`| $[0.05, 0.98]$| 0.8205 | 0.0953 | $\text{Average HR} / \text{Max HR}$ |
| `sleep_debt` | $[0.0, 8.0]$ | 0.3603 | 0.4774 | $\max(0, 8 - \text{SleepHours})$ |

* **Output:** `trimp_refined` (Float scalar).
* **Application & Blending in App:**
  $$\text{TRIMP}_{\text{final}} = 0.80 \cdot \text{TRIMP}_{\text{base}} + 0.20 \cdot \text{Clamp}_{0.6 \text{TRIMP}_{\text{base}}}^{1.4 \text{TRIMP}_{\text{base}}}(\text{TRIMP}_{\text{ML}})$$

---

### 2.2 Model 2: VO2Max Ensemble Refiner (`vo2max_ensemble_refiner.tflite`)

* **Purpose:** Adjusts submaximal VO2Max predictions using biomechanical and metabolic efficiency metrics.
* **Input Vector (8 features):**

| Feature Name | Scale / Range | Scaler Mean ($\mu$) | Scaler Std ($\sigma$) | Description |
| :--- | :--- | :--- | :--- | :--- |
| `speed_to_hr_ratio` | $[0, 0.25]$ | 0.0411 | 0.0044 | Locomotion speed (m/s) / Average HR |
| `mechanical_efficiency` | $[0, 1.0]$ | 0.0685 | 0.0076 | Mechanical load / 100 |
| `grade_factor` | $[-20, 30]$ | 0.5138 | 3.2038 | Elevation gained / distance (%) |
| `cadence_consistency` | $[1.0, 12.0]$ | 6.8546 | 2.6080 | Cadence stability score $\times 8$ |
| `duration` | $\ge 60$ sec | 4055.89 | 866.74 | Total workout duration in seconds |
| `age` | $[13, 95]$ | 34.2032 | 10.4733 | User age in years |
| `weight` | $[30, 200]$ | 70.3078 | 13.7995 | Body weight in kg |
| `gender` | $\{0.0, 1.0\}$ | 0.4998 | 0.5000 | Gender encoding (1 = Male, 0 = Female) |

* **Output:** `vo2_refined` (Float scalar in $\text{ml/kg/min}$).
* **Application & Blending in App:**
  $$\text{VO2Max}_{\text{final}} = (1 - w) \cdot \text{VO2}_{\text{base}} + w \cdot \text{VO2}_{\text{ML}}$$
  where $w = \text{Clamp}_{0.10}^{0.35}(\text{DataConfidenceScore} \times 0.35)$.

---

### 2.3 Model 3: Recovery Regressor (`recovery_regressor.tflite`)

* **Purpose:** Forecasts total hours required for metabolic and neuromuscular recovery post-workout.
* **Input Vector (7 features):**

| Feature Name | Scale / Range | Scaler Mean ($\mu$) | Scaler Std ($\sigma$) | Description |
| :--- | :--- | :--- | :--- | :--- |
| `cumulative_trimp` | $\ge 0$ | 300.2694 | 336.6737 | 24-hour cumulative TRIMP |
| `sleep_duration` | $[0, 16]$ hrs | 7.6315 | 0.8465 | Sleep duration in hours |
| `deep_sleep_pct` | $[0.02, 0.60]$ | 0.0932 | 0.0398 | Deep sleep fraction |
| `rem_sleep_pct` | $[0.02, 0.60]$ | 0.1506 | 0.0351 | REM sleep fraction |
| `morning_hrv` | $[5, 200]$ ms | 34.1370 | 10.3160 | Morning HRV RMSSD in ms |
| `resting_hr_delta` | $[-15, 25]$ bpm| 6.8713 | 2.4575 | Morning RHR minus baseline RHR |
| `tsb` | $[-100, 100]$ | 1.2441 | 68.7239 | Training Stress Balance ($\text{CTL} - \text{ATL}$) |

* **Output:** `predicted_recovery` (Float scalar in hours).
* **Application & Blending in App:**
  $$\text{RecoveryHours} = \text{Clamp}_{1}^{120}\left( \left[0.70 \cdot \text{Rec}_{\text{base}} + 0.30 \cdot \text{Rec}_{\text{ML}}\right] \times \text{StreakMultiplier} \right)$$

---

### 2.4 Model 4: Temporal Risk Engine (`temporal_risk_engine.tflite`)

* **Purpose:** Evaluates non-linear overtraining and injury risk across a 21-day rolling historical window.
* **Input Shape:** `[1, 21, 7]` (21 sequence timesteps $\times$ 7 daily features).
* **Features per Timestep (7):**
  1. `acwr`: Acute:Chronic Workload Ratio ($\text{ATL} / \text{CTL}_{28}$)
  2. `monotony`: Daily Load Mean / Daily Load Standard Deviation over 7 days
  3. `strain`: $\text{Weekly Load} \times \text{Monotony}$
  4. `ctl_slope`: Rate of change in CTL over 7 days ($\Delta \text{CTL} / 7$)
  5. `efficiency_decay`: Loss of speed/HR efficiency over time
  6. `autonomic_instability`: Rolling coefficient of variation of HRV RMSSD
  7. `load_jump`: Single-day TRIMP spike relative to 7-day ATL
* **Normalization Protocol (Non-Leaking Rolling 28-Day Z-Score):**
  To prevent future data leakage during inference and simulation, each day $t$ in the 21-day window is normalized using the mean ($\mu$) and standard deviation ($\sigma$) of the 28 days **prior** to day $t$ ($[t-28, t-1]$):
  $$z_{t, f} = \text{Clamp}_{-8}^{8}\left( \frac{x_{t, f} - \mu_{f, [t-28, t-1]}}{\max(\sigma_{f, [t-28, t-1]}, \text{Floor}_f)} \right)$$
* **Output:** `risk_probability` (Float scalar in $[0.0, 1.0]$).

---

### 2.5 Model 5: Adaptive Load Forecaster (`adaptive_load_forecaster.tflite`)

* **Purpose:** Projects upcoming training workload (TRIMP) for the next 3 workouts based on circadian patterns and training habit history.
* **Input Shape:** `[1, 21, 6]` (21 historical timesteps $\times$ 6 features).
* **Input Scaler Standardization (`input_scaler`):**

| Feature Name | Scaler Mean ($\mu$) | Scaler Std ($\sigma$) | Description |
| :--- | :--- | :--- | :--- |
| `chronotype_sin` | $0.0$ | 0.7071 | $\sin(2\pi \cdot \text{WorkoutHour} / 24)$ |
| `chronotype_cos` | $4.257 \times 10^{-9}$ | 0.7071 | $\cos(2\pi \cdot \text{WorkoutHour} / 24)$ |
| `historical_frequency`| 2.0730 | 0.3612 | Workout frequency per week (28-day window) |
| `typical_intensity` | 0.2001 | 0.3083 | Average intensity factor ($\text{HR}_{\text{avg}} / \text{HR}_{\text{max}}$) |
| `rest_day_proximity` | -0.6103 | 0.6820 | $-\text{DaysSinceLastWorkout}$ |
| `chronic_load` | 150.6496 | 29.6458 | Chronic Training Load ($\text{CTL}_{42}$) |

* **Output Tensor:** `[1, 3]` (Normalized forecast TRIMP for Day+1, Day+2, Day+3).
* **Target Scaler Denormalization (`target_scaler`):**
  $$\hat{y}_i = y_{\text{norm}, i} \cdot \sigma_i + \mu_i$$
  - `forecast_trimp_1`: $\mu_1 = 497.1041, \sigma_1 = 164.7113$
  - `forecast_trimp_2`: $\mu_2 = 499.2868, \sigma_2 = 165.1633$
  - `forecast_trimp_3`: $\mu_3 = 500.7499, \sigma_3 = 165.5393$

---

### 2.6 Model 6: Global Correction Layer (`global_correction_layer.tflite`)

* **Purpose:** Meta-learner network that synthesizes predictions from Models 1–5 alongside user demographics and physiological profiles to produce the final readiness score.
* **Input Vector (24 features):**

| Feature Index | Feature Name | Mean ($\mu$) | Std ($\sigma$) | Source |
| :---: | :--- | :--- | :--- | :--- |
| 0 | `risk_probability` | 0.7907 | 0.1619 | Output from Model 4 |
| 1 | `predicted_recovery` | 38.7152 | 24.9233 | Output from Model 3 |
| 2 | `algorithmic_readiness`| 55.7184 | 38.3058 | Deterministic baseline readiness |
| 3 | `consistency_streak` | 0.3951 | 0.6892 | Streak days / 21 |
| 4 | `confidence_score` | 0.9665 | 0.0204 | Data confidence ($0.33, 0.66, 1.0$) |
| 5 | `trimp_refined` | 2.9765 | 4.5433 | Output from Model 1 |
| 6 | `vo2_refined` | 16.4154 | 25.4831 | Output from Model 2 |
| 7 | `forecast_trimp_1` | 470.3062 | 96.2650 | Day+1 output from Model 5 |
| 8 | `forecast_trimp_2` | 472.6146 | 96.4441 | Day+2 output from Model 5 |
| 9 | `forecast_trimp_3` | 473.7011 | 96.3805 | Day+3 output from Model 5 |
| 10 | `age` | 34.2262 | 10.5016 | User profile age |
| 11 | `weight` | 70.1772 | 13.8066 | User weight in kg |
| 12 | `gender` | 0.4989 | 0.5000 | User gender (1 = Male, 0 = Female) |
| 13 | `height` | 173.5486 | 8.7509 | User height in cm |
| 14 | `training_age` | 4.3639 | 2.9016 | Years of training experience |
| 15 | `fitness` | 0.6304 | 0.1533 | Chronic Training Load ($\text{CTL}$) |
| 16 | `recovery_speed` | 1.1284 | 0.1954 | Historical recovery rate multiplier |
| 17 | `heat_tolerance` | 0.6763 | 0.1884 | Heat drift resistance score |
| 18 | `injury_proneness` | 0.3240 | 0.1639 | High-load vs poor-recovery risk proxy |
| 19 | `rest_hr` | 65.6052 | 4.3020 | Baseline resting HR |
| 20 | `max_hr` | 183.3679 | 9.0266 | Baseline max HR |
| 21 | `baseline_rmssd` | 46.2989 | 13.0969 | 28-day baseline HRV RMSSD |
| 22 | `baseline_vo2` | 56.0270 | 9.9137 | 28-day baseline VO2Max |
| 23 | `chronotype` | 0.5005 | 0.1976 | Normalized modal workout hour ($0..1$) |

* **Output:** `readinessScore` (Float scalar in $[0.0, 100.0]$).
* **Final Synthesis Formula in App:**
  $$\text{FinalReadinessScore} = \text{Clamp}_{0}^{100}\Big(0.65 \cdot \text{Readiness}_{\text{algo}} + 0.35 \cdot \text{Readiness}_{\text{M6}}\Big)$$

---

## 3. Implementation Code References

The ML algorithms and pipeline abstractions are implemented across the following codebase components:

| Component | File Path | Key Responsibilities |
| :--- | :--- | :--- |
| **Model Registry** | [AIFeatureVector.kt](file:///home/jay/Desktop/MiFitnessAnalyzer%20(Copy%202)/app/src/main/java/com/jay/fitnessanalyzer/domain/model/AIFeatureVector.kt) | Defines input feature data classes `M1_TrimpInput` through `M6_GlobalInput` |
| **Inference Engine** | [EnsembleInferenceEngine.kt](file:///home/jay/Desktop/MiFitnessAnalyzer%20(Copy%202)/app/src/main/java/com/jay/fitnessanalyzer/domain/usecase/EnsembleInferenceEngine.kt) | TFLite interpreter loading, NNAPI hardware acceleration, `.scaler.json` parsing, memory buffering |
| **Pipeline Interface** | [FitnessPredictionPipeline.kt](file:///home/jay/Desktop/MiFitnessAnalyzer%20(Copy%202)/app/src/main/java/com/jay/fitnessanalyzer/domain/usecase/FitnessPredictionPipeline.kt) | Swappable pipeline contract decouples domain logic from specific model topologies |
| **Ensemble Adapter** | [LegacyEnsemblePipeline.kt](file:///home/jay/Desktop/MiFitnessAnalyzer%20(Copy%202)/app/src/main/java/com/jay/fitnessanalyzer/domain/usecase/LegacyEnsemblePipeline.kt) | Unit scaling, feature alignment, and safety fallbacks between domain models and TFLite models |
| **Physics Calculation** | [CalculateAdvancedMetricsUseCase.kt](file:///home/jay/Desktop/MiFitnessAnalyzer%20(Copy%202)/app/src/main/java/com/jay/fitnessanalyzer/domain/usecase/CalculateAdvancedMetricsUseCase.kt) | Banister TRIMP, zones, submax VO2Max formulas, aerobic decoupling, and recovery calculation |
| **Longitudinal Trends** | [AnalyzeTrainingTrendsUseCase.kt](file:///home/jay/Desktop/MiFitnessAnalyzer%20(Copy%202)/app/src/main/java/com/jay/fitnessanalyzer/domain/usecase/AnalyzeTrainingTrendsUseCase.kt) | Orchestrates CTL/ATL/TSB trends, calls pipeline `predictTrends()`, feeds UI state |
| **Simulation Engine** | [SimulationEngine.kt](file:///home/jay/Desktop/MiFitnessAnalyzer%20(Copy%202)/app/src/main/java/com/jay/fitnessanalyzer/domain/usecase/SimulationEngine.kt) | Predicts hypothetical workout impact deltas across Effort Contexts (Recovery, Endurance, Threshold, Interval) |
| **Load Forecaster** | [LoadForecaster.kt](file:///home/jay/Desktop/MiFitnessAnalyzer%20(Copy%202)/app/src/main/java/com/jay/fitnessanalyzer/domain/usecase/LoadForecaster.kt) | Projects ACWR over multi-day schedules combining planned workouts and Model 5 TRIMP forecast |

---

## 4. Reproducibility & Verification Guide

To reproduce or verify model inferences independently:

1. **Feature Extraction:**
   Run raw heart-rate time-series and workout metrics through `CalculateAdvancedMetricsUseCase`. Ensure Banister TRIMP and HRR fractions use Karvonen max/rest HR thresholds.
2. **Scaler Standardization:**
   For each model $M_i$, take the raw feature vector $\mathbf{x}$ and subtract $\boldsymbol{\mu}_i$, then divide element-wise by $\boldsymbol{\sigma}_i$ (clamping the resulting Z-scores to $[-8.0, 8.0]$).
3. **Temporal Sequence Buffering (M4 & M5):**
   - For M4, buffer 21 consecutive days of 7 features into shape `[1, 21, 7]`. Apply non-leaking rolling 28-day Z-score normalization for each timestep.
   - For M5, buffer 21 consecutive days of 6 features into shape `[1, 21, 6]`.
4. **Model Execution:**
   Execute TFLite models $M_1$ through $M_6$ sequentially. Multiply $M_5$'s raw predictions by target standard deviations and add target means. Pass outputs of $M_1 \dots M_5$ into $M_6$.
5. **Convex Blending:**
   Apply 65% deterministic + 35% ML weighting for final readiness score to guarantee stability.
