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

- Phase 2 (Step 1): Implemented LlmClient interface, LlmClientException, and GeminiClient (Java 21 HttpClient + Jackson, x-goog-api-key header) with offline JUnit 5 unit tests.
