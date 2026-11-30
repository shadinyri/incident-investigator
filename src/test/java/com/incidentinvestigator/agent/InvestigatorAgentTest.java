package com.incidentinvestigator.agent;

import com.incidentinvestigator.detector.Anomaly;
import com.incidentinvestigator.generator.IncidentScenario;
import com.incidentinvestigator.generator.LogEntry;
import com.incidentinvestigator.generator.ScenarioType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InvestigatorAgentTest {

    @Test
    @DisplayName("Short-circuit when anomalies list is empty or null, without calling LlmClient")
    void testEmptyAnomaliesShortCircuit() {
        StubLlmClient stubLlm = new StubLlmClient(null);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);

        Instant now = Instant.now();
        IncidentScenario scenario = new IncidentScenario(
                ScenarioType.LATENCY_SPIKE,
                "Test Scenario",
                "SecretDatabaseConnectionPoolExhaustion",
                List.of(),
                List.of(new LogEntry(now, "INFO", "Server started", "app"))
        );

        InvestigationReport report1 = agent.investigate(scenario, List.of());
        InvestigationReport report2 = agent.investigate(scenario, null);

        assertEquals("No anomalies detected", report1.rootCause());
        assertEquals(1.0, report1.confidence());
        assertEquals("No action required.", report1.recommendedAction());

        assertEquals("No anomalies detected", report2.rootCause());
        assertEquals(1.0, report2.confidence());

        assertNull(stubLlm.capturedPrompt, "LlmClient should not be called when anomalies are empty or null");
    }

    @Test
    @DisplayName("Successfully parse valid JSON response into InvestigationReport")
    void testValidJsonResponseParsing() {
        String jsonResponse = """
                {
                  "rootCause": "Database connection pool exhausted due to high traffic spike",
                  "confidence": 0.92,
                  "evidence": [
                    "Latency spike anomaly observed on database query time",
                    "ERROR log entry: Connection timeout acquiring from pool"
                  ],
                  "recommendedAction": "Scale up database connection pool max size and optimize slow queries"
                }
                """;

        StubLlmClient stubLlm = new StubLlmClient(jsonResponse);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);

        Instant now = Instant.now();
        IncidentScenario scenario = new IncidentScenario(
                ScenarioType.LATENCY_SPIKE,
                "Latency Scenario",
                "SecretRootCauseShouldNotLeak",
                List.of(),
                List.of(new LogEntry(now, "ERROR", "Connection timeout", "db"))
        );

        Anomaly anomaly = new Anomaly("db.latency.ms", now, 1500.0, 4.5);
        InvestigationReport report = agent.investigate(scenario, List.of(anomaly));

        assertEquals("Database connection pool exhausted due to high traffic spike", report.rootCause());
        assertEquals(0.92, report.confidence());
        assertEquals(2, report.evidence().size());
        assertEquals("Scale up database connection pool max size and optimize slow queries", report.recommendedAction());
    }

    @Test
    @DisplayName("Successfully parse Markdown-fenced JSON response (```json ... ```)")
    void testMarkdownFencedJsonParsing() {
        String fencedResponse = """
                ```json
                {
                  "rootCause": "Memory leak in caching layer",
                  "confidence": 0.88,
                  "evidence": ["High heap usage anomaly detected"],
                  "recommendedAction": "Restart service and inspect cache eviction policy"
                }
                ```
                """;

        StubLlmClient stubLlm = new StubLlmClient(fencedResponse);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);

        Instant now = Instant.now();
        IncidentScenario scenario = new IncidentScenario(
                ScenarioType.MEMORY_LEAK,
                "Memory Scenario",
                "SecretLeakGroundTruth",
                List.of(),
                List.of()
        );

        Anomaly anomaly = new Anomaly("jvm.heap.used", now, 95.0, 3.8);
        InvestigationReport report = agent.investigate(scenario, List.of(anomaly));

        assertEquals("Memory leak in caching layer", report.rootCause());
        assertEquals(0.88, report.confidence());
        assertEquals("Restart service and inspect cache eviction policy", report.recommendedAction());
    }

    @Test
    @DisplayName("Throw LlmClientException on malformed or invalid JSON response")
    void testMalformedJsonHandling() {
        StubLlmClient stubLlm = new StubLlmClient("not valid json content");
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);

        Instant now = Instant.now();
        IncidentScenario scenario = new IncidentScenario(
                ScenarioType.DB_POOL_EXHAUSTION,
                "DB Scenario",
                "SecretDBTruth",
                List.of(),
                List.of()
        );

        Anomaly anomaly = new Anomaly("db.connections.active", now, 100.0, 5.1);

        assertThrows(LlmClientException.class, () -> agent.investigate(scenario, List.of(anomaly)));
    }

    @Test
    @DisplayName("CRITICAL: Verify prompt contains anomalies and correlated logs, and NEVER leaks groundTruthCause or scenarioType")
    void testPromptContentAndAntiLeakage() {
        String jsonResponse = """
                {
                  "rootCause": "Simulated cause",
                  "confidence": 0.90,
                  "evidence": ["Some evidence"],
                  "recommendedAction": "Fix it"
                }
                """;

        StubLlmClient stubLlm = new StubLlmClient(jsonResponse);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);

        Instant now = Instant.now();
        String secretGroundTruth = "TopSecretDatabaseRootCauseXYZ123";
        String scenarioTypeStr = "DB_POOL_EXHAUSTION";

        IncidentScenario scenario = new IncidentScenario(
                ScenarioType.DB_POOL_EXHAUSTION,
                "Secret Scenario",
                secretGroundTruth,
                List.of(),
                List.of(
                        new LogEntry(now, "ERROR", "Pool exhausted completely", "db-pool"),
                        new LogEntry(now.minusSeconds(60), "INFO", "Routine health check", "monitor")
                )
        );

        Anomaly anomaly = new Anomaly("pool.active", now, 50.0, 4.0);
        agent.investigate(scenario, List.of(anomaly));

        assertNotNull(stubLlm.capturedPrompt);
        String prompt = stubLlm.capturedPrompt;

        // Verify prompt contains anomalies and correlated logs
        assertTrue(prompt.contains("pool.active"), "Prompt should contain anomaly metric name");
        assertTrue(prompt.contains("Pool exhausted completely"), "Prompt should contain correlated ERROR log");
        assertFalse(prompt.contains("Routine health check"), "Prompt should filter out non-correlated routine INFO logs far from anomaly timestamp");

        // CRITICAL ANTI-LEAKAGE ASSERTIONS
        assertFalse(prompt.contains(secretGroundTruth), "CRITICAL: Prompt MUST NOT contain groundTruthCause!");
        assertFalse(prompt.contains(scenarioTypeStr), "CRITICAL: Prompt MUST NOT contain scenarioType!");
    }

    @Test
    @DisplayName("Validate confidence range and non-blank fields")
    void testResponseValidation() {
        // Confidence out of range (> 1.0)
        String invalidConfidenceJson = """
                {
                  "rootCause": "Valid cause",
                  "confidence": 1.5,
                  "evidence": ["Evidence"],
                  "recommendedAction": "Action"
                }
                """;
        StubLlmClient stubLlm1 = new StubLlmClient(invalidConfidenceJson);
        InvestigatorAgent agent1 = new InvestigatorAgent(stubLlm1);
        Instant now = Instant.now();
        IncidentScenario scenario = new IncidentScenario(ScenarioType.LATENCY_SPIKE, "S", "GT", List.of(), List.of());
        Anomaly anomaly = new Anomaly("metric", now, 10.0, 2.0);

        assertThrows(LlmClientException.class, () -> agent1.investigate(scenario, List.of(anomaly)));

        // Blank rootCause
        String blankCauseJson = """
                {
                  "rootCause": "   ",
                  "confidence": 0.9,
                  "evidence": ["Evidence"],
                  "recommendedAction": "Action"
                }
                """;
        StubLlmClient stubLlm2 = new StubLlmClient(blankCauseJson);
        InvestigatorAgent agent2 = new InvestigatorAgent(stubLlm2);
        assertThrows(LlmClientException.class, () -> agent2.investigate(scenario, List.of(anomaly)));
    }

    // Stub LlmClient for testing
    private static class StubLlmClient implements LlmClient {
        private final String responseToReturn;
        private String capturedPrompt;

        StubLlmClient(String responseToReturn) {
            this.responseToReturn = responseToReturn;
        }

        @Override
        public String generate(String prompt) {
            this.capturedPrompt = prompt;
            return responseToReturn;
        }
    }
}
