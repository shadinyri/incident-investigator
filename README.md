# Incident Investigator

An end-to-end, testable **Java 21** system for automated incident detection, LLM-assisted root cause analysis, and quantitative evaluation.

The pipeline simulates realistic service telemetry (metrics + logs), detects statistical anomalies using a rolling Z-score detector, correlates anomalous windows with log entries, and queries the **Google Gemini REST API** to produce structured root-cause investigation reports.

---

## Architecture

The project is organized into four decoupled packages with a CLI entry point:

```text
SyntheticIncidentGenerator ──▶ RollingZScoreDetector ──▶ InvestigatorAgent ──▶ IncidentEvaluator
   (Metrics & Logs)             (Statistical Anomalies)    (LlmClient / Gemini)   (Metrics & Report)
```

| Package | Core Components | Responsibility |
| :--- | :--- | :--- |
| `com.incidentinvestigator.generator` | `SyntheticIncidentGenerator`, `IncidentScenario`, `ScenarioType`, `MetricPoint`, `LogEntry` | Generates deterministic, seeded incident scenarios (`LATENCY_SPIKE`, `MEMORY_LEAK`, `DB_POOL_EXHAUSTION`) with correlated metrics and logs. |
| `com.incidentinvestigator.detector` | `RollingZScoreDetector`, `Anomaly` | Detects statistical anomalies over time-series metrics using a configurable rolling window and Z-score threshold. |
| `com.incidentinvestigator.agent` | `LlmClient`, `GeminiClient`, `InvestigatorAgent`, `InvestigationReport`, `LlmClientException` | Correlates detected anomalies with relevant logs, queries the Gemini API via Java 21 `HttpClient`, parses strict JSON responses with Jackson, and validates output fields. |
| `com.incidentinvestigator.eval` | `IncidentEvaluator`, `EvaluationSummary`, `ScenarioEvalResult` | Runs batch evaluations across scenarios, measures latency and accuracy via keyword matching, isolates per-scenario failures, and formats summary reports. |
| `com.incidentinvestigator` | `Main` | CLI runner for end-to-end execution against the live Gemini API. |

---

## Key Engineering Highlights

* **100% Offline Unit Test Suite:** All 28 JUnit 5 tests run completely offline without network calls. `GeminiClient` supports injected `HttpClient` mocks, while `InvestigatorAgent` and `IncidentEvaluator` depend on the `LlmClient` interface for clean stubbing.
* **Strict Anti-Data-Leakage:** `InvestigatorAgent` never includes `groundTruthCause` or `scenarioType` in LLM prompts, enforced by automated unit test assertions.
* **Defensive Parsing & Validation:** Strips accidental Markdown code fences (` ```json `) from LLM outputs, validates non-blank fields and confidence bounds (`[0.0, 1.0]`), and short-circuits without calling the LLM when no anomalies are detected.
* **Security & Resilience:** Passes the API key via the `x-goog-api-key` HTTP header (never in URL query parameters), restores thread interrupt status on `InterruptedException`, guards against division-by-zero (`NaN`) in evaluation metrics, and isolates `LlmClientException` per scenario so a single failure never aborts a batch.
* **Zero Heavy Frameworks:** Built purely with **Java 21** (records, `java.net.http.HttpClient`), **Maven**, **Jackson Databind**, and **JUnit 5**.

---

## Getting Started

### Prerequisites
* **Java 21** (JDK 21+)
* **Maven 3.8+**
* A Google Gemini API key (only required for live end-to-end execution)

### 1. Run Offline Unit Tests
No API key or internet connection is required:

```bash
mvn clean test
```

Expected output: `Tests run: 28, Failures: 0, Errors: 0, Skipped: 0` (`BUILD SUCCESS`).

### 2. Run Live End-to-End Evaluation
Set your `GEMINI_API_KEY` environment variable (and optionally override the default model `gemini-3.5-flash-lite` via `GEMINI_MODEL`):

```bash
export GEMINI_API_KEY="your-api-key-here"
# Optional: export GEMINI_MODEL="gemini-3.5-flash-lite"

mvn compile exec:java -Dexec.mainClass="com.incidentinvestigator.Main"
```

---

## Sample Evaluation Results

Executed end-to-end using **`gemini-3.5-flash-lite`** across all 3 seeded scenarios (`seed = 42L`):

| Scenario Type | Anomalies Detected | Root Cause Matched | Confidence | Latency | Status |
| :--- | :---: | :---: | :---: | :---: | :---: |
| `LATENCY_SPIKE` | 10 | YES | 0.98 | 1423 ms | SUCCESS |
| `MEMORY_LEAK` | 31 | YES | 0.95 | 1017 ms | SUCCESS |
| `DB_POOL_EXHAUSTION` | 11 | YES | 0.95 | 985 ms | SUCCESS |

* **Total Scenarios:** 3
* **Total Anomalies Detected:** 52
* **Overall Accuracy:** 100.0% (3 / 3)
* **Average Confidence:** 0.96

---

## Limitations & Future Work

While the 100% accuracy confirms end-to-end pipeline correctness, several methodological limitations apply:

1. **Small Sample Size:** Current benchmarking evaluates 3 scenarios using a single fixed seed (`42L`). Expanding to multi-seed batches and adding healthy (no-incident) scenarios would enable measuring False Positive Rates (FPR).
2. **Synthetic Telemetry:** Generated logs and metrics are cleaner than noisy, multi-service production telemetry with cascading failures.
3. **Keyword-Based Evaluation:** Case-insensitive keyword matching is deterministic and fast, but can miss valid paraphrased root causes or produce false matches. Upgrading to semantic similarity or an LLM-as-a-Judge evaluator (with calibration) would improve scoring fidelity.
4. **Retry & Backoff:** Adding exponential backoff for transient HTTP `429` / `5xx` responses in `GeminiClient` would improve production reliability.
