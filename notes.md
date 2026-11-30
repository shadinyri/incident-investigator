## Delegated Tasks

## Agent Mistakes & Fixes

## Key Design Decisions

- Phase 0: Generated Java 21 Maven skeleton (4 packages, JUnit 5, README) via Gemini CLI. Verified plan and pom.xml before approval.
- Phase 1: Implemented core models (records), `SyntheticIncidentGenerator` (seeded), and `RollingZScoreDetector`.
    - `SyntheticIncidentGenerator` supports `LATENCY_SPIKE`, `MEMORY_LEAK`, and `DB_POOL_EXHAUSTION`.
    - `RollingZScoreDetector` handles multi-metric grouping and previous-window baseline calculation.
    - Added 9 JUnit 5 tests covering all core functionality.

- Phase 1: Implemented seeded SyntheticIncidentGenerator (3 scenarios) and RollingZScoreDetector using Java 21 records with 9 passing JUnit 5 tests. Noted zero-variance spike edge case for future refinement.
- Phase 2 (Step 1): Implemented Gemini REST API client and LLM agent infrastructure:
    - Added `com.fasterxml.jackson.core:jackson-databind` to `pom.xml`.
    - Created `LlmClient` interface and `LlmClientException` runtime exception.
    - Implemented `GeminiClient` using Java 21 `HttpClient` and Jackson, passing the API key via `x-goog-api-key` header, supporting configurable models (defaulting to `gemini-2.5-flash`), timeouts, and proper interrupt status restoration.
    - Added 8 comprehensive JUnit 5 unit tests covering request serialization, response parsing, error handling (429, 500, malformed JSON, missing API key, network errors, interruption), running entirely offline.

- Phase 2 (Step 2): Implemented InvestigationReport and InvestigatorAgent:
    - Created immutable `InvestigationReport` record with defensive copying of evidence list and strict validation (`rootCause`, `confidence` in [0.0, 1.0], `recommendedAction`).
    - Implemented `InvestigatorAgent` concrete class with constructor injection for `LlmClient`.
    - Implemented anomaly-driven short-circuit ("No anomalies detected") without LLM calls when anomalies are null/empty.
    - Implemented log correlation (WARN/ERROR or within 15s of anomaly timestamps) and structured prompt generation (with explicit anti-leakage assurance ensuring `groundTruthCause` and `scenarioType` are never included).
    - Added Markdown code fence stripping (` ```json `) and Jackson-based response parsing/validation.
    - Added 6 comprehensive JUnit 5 unit tests (`InvestigatorAgentTest`) using stub `LlmClient` covering valid JSON, markdown fences, short-circuit, malformed JSON, anti-leakage verification, and range validation (all 23 project tests passing).

- Phase 2 (Step 1): Implemented LlmClient interface, LlmClientException, and GeminiClient (Java 21 HttpClient + Jackson, x-goog-api-key header) with offline JUnit 5 unit tests.

- Phase 2 (Step 2): Implemented InvestigationReport record and InvestigatorAgent with log correlation, Markdown-fence stripping, strict validation, and anti-data-leakage prompt checks (all offline JUnit 5 tests passing).

- Phase 3 (eval): Implemented EvaluationSummary, ScenarioEvalResult, IncidentEvaluator (keyword root-cause matching, per-scenario error isolation, formatted report), and 5 offline JUnit 5 tests (28 total passing).

- Phase 3 (CLI Runner): Implemented Main.java to run end-to-end evaluation across all 3 seeded scenarios with GeminiClient and print formatted report.

- End-to-End Run: Switched default model to gemini-3.5-flash-lite (with GEMINI_MODEL env override), added error details to report, and verified 3/3 (100%) root-cause accuracy on seeded scenarios.
