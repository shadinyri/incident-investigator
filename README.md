# Incident Investigator

![Java CI (Maven)](https://github.com/shadinyri/incident-investigator/actions/workflows/ci.yml/badge.svg)

An agentic root-cause analysis (RCA) system built in **Java 21** that detects telemetry anomalies and autonomously investigates simulated production incidents using multi-step LLM tool calling (Gemini REST API), benchmarked against a deterministic regex baseline.

---

## Architecture & Pipeline

The system separates statistical anomaly detection from causal investigation to prevent label leakage and isolate deterministic logic from non-deterministic LLM reasoning:

1. **Deterministic Telemetry Generator (`SyntheticIncidentGenerator`)**: Generates seeded, multi-signal incident scenarios (`LATENCY_SPIKE`, `MEMORY_LEAK`, `DB_POOL_EXHAUSTION`, and `HEALTHY` baseline noise) containing time-series metrics, structured logs, and deployment events. Ground-truth causes are stripped from the agent context to enforce strict zero-leakage evaluation.
2. **Statistical Anomaly Detector (`RollingZScoreDetector`)**: Scans time-series metrics using a sliding window (`window = 10`, `threshold = 2.0σ`) to flag anomalous data points before invoking the investigator.
3. **Agentic Investigation Loop (`InvestigatorAgent` & `GeminiClient`)**: Executes a bounded multi-step tool-calling loop (up to 6 turns) over Java 21 `HttpClient` and Jackson. The agent autonomously queries three diagnostic tools (`queryLogs`, `getMetrics`, `recentDeployments`), preserves `thoughtSignature` metadata across conversation turns, and handles transient `429`/`5xx` responses via testable exponential backoff (`Sleeper` injection).
4. **Multi-Seed Evaluation Harness (`IncidentEvaluator`)**: Benchmarks the agent against `RegexBaselineInvestigator` across multiple random seeds with **incremental JSONL checkpointing** (`benchmark_checkpoint.jsonl`), tracking Accuracy, False Positive Rate (FPR), Confidence, and Latency.

---

## Live Benchmark Results

Evaluated across **3 seeds (`[1, 2, 3]`)** covering **12 total scenarios** (9 fault scenarios + 3 healthy operational baselines) using `gemini-3.5-flash-lite`:

| Metric | Agentic LLM (`InvestigatorAgent`) | Regex Baseline | Delta |
| :--- | :---: | :---: | :---: |
| **Overall Accuracy** | **91.7%** (11 / 12) | 100.0% (12 / 12) | -8.3% |
| **Fault Scenario Recall** | **100.0%** (9 / 9) | 100.0% (9 / 9) | 0.0% |
| **False Positive Rate (FPR)** | **33.3%** (1 / 3) | 0.0% (0 / 3) | +33.3% |
| **Average Confidence** | **0.93** | 0.95 | -0.02 |
| **Average Latency** | **3318.3 ms** | 0.4 ms | +3317.9 ms |

### Key Engineering Findings & Trade-offs
* **Zero-Rule Fault Generalization:** `InvestigatorAgent` achieved **100% recall (9/9)** across all latency spikes, memory leaks, and database connection pool exhaustions without hardcoded log patterns, whereas the regex baseline relies on brittle rules tailored to known synthetic templates.
* **Upstream Noise & Confirmation Bias (`33.3%` FPR):** In `HEALTHY` scenarios, the `2.0σ` statistical detector occasionally flags normal Gaussian noise (5-10 points per 100-step series). While the agent correctly dismissed false alarms in **2 out of 3** healthy runs, one run exhibited confirmation bias (`confidence = 0.85`), highlighting the sensitivity of agentic investigators to upstream detector thresholds.
* **Resilient Execution Under Free-Tier Quotas:** Multi-step tool calling consumes 2-3 API requests per scenario, exceeding the Gemini Free Tier rate limit (`15 RPM`) during continuous batch runs. Incremental JSONL checkpointing persists completed scenario evaluations atomically, allowing interrupted benchmarks to resume seamlessly with zero redundant API calls.

---

## Key Engineering Highlights
* **48 Offline Unit & Integration Tests (JUnit 5):** Fast, deterministic test suite covering Z-score math, data-leakage guards, tool-calling state machines, retry/backoff timing via `Sleeper` injection, and JSONL checkpoint recovery—verified automatically on every push via **GitHub Actions CI**.
* **Zero Heavy Framework Overhead:** Built directly on standard Java 21 (`java.net.http.HttpClient`, records, pattern matching) and Jackson for transparent control over REST payloads, tool schemas, and conversation state.

---

## Quickstart

### 1. Run Offline Test Suite (No API Key Required)
```bash
mvn clean test
```

### 2. Run Multi-Seed Live Benchmark
Set your Gemini API key (and optionally override the model via `GEMINI_MODEL`):
```bash
export GEMINI_API_KEY="your-api-key"
mvn compile exec:java -Dexec.mainClass="com.incidentinvestigator.Main"
```
To run with a custom number of seeds (e.g., 5 seeds = 20 scenarios):
```bash
mvn compile exec:java -Dexec.mainClass="com.incidentinvestigator.Main" -Dexec.args="5"
```

---

## Limitations & Future Work
* **Synthetic Telemetry:** Current metrics and logs are generated deterministically; integrating OpenTelemetry / Prometheus adapters would validate performance on noisy production traces.
* **FPR Calibration:** Tuning the `RollingZScoreDetector` threshold (e.g., `2.5σ`-`3.0σ`) or adding a verification step before concluding an incident occurs can reduce false positives on healthy baselines.
