## Delegated Tasks

## Agent Mistakes & Fixes

## Key Design Decisions

- Phase 0: Generated Java 21 Maven skeleton (4 packages, JUnit 5, README) via Gemini CLI. Verified plan and pom.xml before approval.
- Phase 1: Implemented core models (records), `SyntheticIncidentGenerator` (seeded), and `RollingZScoreDetector`.
    - `SyntheticIncidentGenerator` supports `LATENCY_SPIKE`, `MEMORY_LEAK`, and `DB_POOL_EXHAUSTION`.
    - `RollingZScoreDetector` handles multi-metric grouping and previous-window baseline calculation.
    - Added 9 JUnit 5 tests covering all core functionality.

- Phase 1: Implemented seeded SyntheticIncidentGenerator (3 scenarios) and RollingZScoreDetector using Java 21 records with 9 passing JUnit 5 tests. Noted zero-variance spike edge case for future refinement.
