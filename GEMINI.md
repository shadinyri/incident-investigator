# Project Rules: incident-investigator

- **Stack:** Java 21, Maven, Jackson Databind, JUnit 5. Do not add new dependencies to `pom.xml` without approval.
- **Packages:** `generator`, `detector`, `agent`, `eval`, and `com.incidentinvestigator.Main`.
- **Workflow:** Always propose a concise plan and wait for approval before editing files. Explain changes clearly.
- **Testing:** Write offline JUnit 5 tests first (or alongside code). `mvn clean test` must remain 100% offline with zero network calls.
- **Security:** Never hardcode or commit API keys or secrets. Always read `GEMINI_API_KEY` from environment variables.
- **Data Integrity:** Never leak `groundTruthCause` or `scenarioType` into LLM prompts.
- **Code Style:** Use Java 21 records for immutable DTOs, keep methods concise and readable, and guard against division-by-zero (`NaN`).
