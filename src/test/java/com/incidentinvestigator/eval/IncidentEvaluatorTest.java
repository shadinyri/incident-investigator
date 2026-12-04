package com.incidentinvestigator.eval;

import com.incidentinvestigator.agent.InvestigatorAgent;
import com.incidentinvestigator.agent.LlmClient;
import com.incidentinvestigator.agent.LlmClientException;
import com.incidentinvestigator.detector.RollingZScoreDetector;
import com.incidentinvestigator.generator.IncidentScenario;
import com.incidentinvestigator.generator.LogEntry;
import com.incidentinvestigator.generator.MetricPoint;
import com.incidentinvestigator.generator.ScenarioType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class IncidentEvaluatorTest {

    private IncidentScenario createTestScenario(ScenarioType type, String name, double spikeValue) {
        Instant now = Instant.now();
        List<MetricPoint> metrics = List.of(
                new MetricPoint("metric.value", now.plusSeconds(0), 10.1),
                new MetricPoint("metric.value", now.plusSeconds(1), 9.9),
                new MetricPoint("metric.value", now.plusSeconds(2), 10.0),
                new MetricPoint("metric.value", now.plusSeconds(3), 10.2),
                new MetricPoint("metric.value", now.plusSeconds(4), 9.8),
                new MetricPoint("metric.value", now.plusSeconds(5), spikeValue)
        );
        List<LogEntry> logs = List.of(
                new LogEntry(now.plusSeconds(5), "ERROR", "Anomaly detected in system", "app")
        );
        return new IncidentScenario(type, name, "Ground truth description", metrics, logs);
    }

    @Test
    @DisplayName("Evaluate full match scenario successfully")
    void testEvaluateFullMatch() {
        String jsonResponse = """
                {
                  "rootCause": "Database timeout and latency spike",
                  "confidence": 0.95,
                  "evidence": ["High latency metric", "Error log"],
                  "recommendedAction": "Scale up"
                }
                """;
        LlmClient stubLlm = prompt -> jsonResponse;
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.0);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);
        IncidentEvaluator evaluator = new IncidentEvaluator(detector, agent);

        IncidentScenario scenario = createTestScenario(ScenarioType.LATENCY_SPIKE, "Latency Test", 100.0);
        EvaluationSummary summary = evaluator.evaluate(List.of(scenario));

        assertEquals(1, summary.totalScenarios());
        assertEquals(1, summary.rootCauseMatchedCount());
        assertEquals(1.0, summary.accuracy());
        assertEquals(0.95, summary.averageConfidence());
        assertTrue(summary.results().get(0).rootCauseMatched());
        assertNull(summary.results().get(0).error());
    }

    @Test
    @DisplayName("Evaluate partial match scenarios (one match, one mismatch)")
    void testEvaluatePartialMatch() {
        LlmClient stubLlm = new LlmClient() {
            private int callCount = 0;
            @Override
            public String generate(String prompt) {
                callCount++;
                if (callCount == 1) {
                    return """
                            {
                              "rootCause": "Database connection timeout issue",
                              "confidence": 0.90,
                              "evidence": ["Timeout"],
                              "recommendedAction": "Fix DB"
                            }
                            """;
                } else {
                    return """
                            {
                              "rootCause": "Network interface down",
                              "confidence": 0.80,
                              "evidence": ["Network error"],
                              "recommendedAction": "Check network"
                            }
                            """;
                }
            }
        };

        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.0);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);
        IncidentEvaluator evaluator = new IncidentEvaluator(detector, agent);

        IncidentScenario scenario1 = createTestScenario(ScenarioType.LATENCY_SPIKE, "Latency Scenario", 100.0);
        IncidentScenario scenario2 = createTestScenario(ScenarioType.MEMORY_LEAK, "Memory Scenario", 100.0);

        EvaluationSummary summary = evaluator.evaluate(List.of(scenario1, scenario2));

        assertEquals(2, summary.totalScenarios());
        assertEquals(1, summary.rootCauseMatchedCount());
        assertEquals(0.5, summary.accuracy());
        assertEquals(0.85, summary.averageConfidence(), 0.001);
        assertTrue(summary.results().get(0).rootCauseMatched());
        assertFalse(summary.results().get(1).rootCauseMatched());
    }

    @Test
    @DisplayName("Resilience to per-scenario LlmClientException")
    void testPerScenarioExceptionResilience() {
        LlmClient stubLlm = new LlmClient() {
            private int callCount = 0;
            @Override
            public String generate(String prompt) {
                callCount++;
                if (callCount == 1) {
                    throw new LlmClientException("LLM API rate limit exceeded");
                }
                return """
                        {
                          "rootCause": "Database connection pool exhausted",
                          "confidence": 0.95,
                          "evidence": ["Pool full"],
                          "recommendedAction": "Expand pool"
                        }
                        """;
            }
        };

        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.0);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);
        IncidentEvaluator evaluator = new IncidentEvaluator(detector, agent);

        IncidentScenario scenario1 = createTestScenario(ScenarioType.DB_POOL_EXHAUSTION, "Failing Scenario", 100.0);
        IncidentScenario scenario2 = createTestScenario(ScenarioType.DB_POOL_EXHAUSTION, "Successful Scenario", 100.0);

        EvaluationSummary summary = evaluator.evaluate(List.of(scenario1, scenario2));

        assertEquals(2, summary.totalScenarios());
        assertEquals(1, summary.rootCauseMatchedCount());
        assertEquals(0.5, summary.accuracy());

        // First scenario should have error
        ScenarioEvalResult res1 = summary.results().get(0);
        assertNotNull(res1.error());
        assertTrue(res1.error().contains("LLM API rate limit exceeded"));
        assertTrue(res1.predictedCause().startsWith("ERROR:"));
        assertFalse(res1.rootCauseMatched());

        // Second scenario should succeed
        ScenarioEvalResult res2 = summary.results().get(1);
        assertNull(res2.error());
        assertTrue(res2.rootCauseMatched());
    }

    @Test
    @DisplayName("Empty list and null scenarios zero-division guard")
    void testEmptyListZeroDivisionGuard() {
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.0);
        InvestigatorAgent agent = new InvestigatorAgent(prompt -> "{}");
        IncidentEvaluator evaluator = new IncidentEvaluator(detector, agent);

        EvaluationSummary summaryNull = evaluator.evaluate(null);
        assertNotNull(summaryNull);
        assertEquals(0, summaryNull.totalScenarios());
        assertEquals(0.0, summaryNull.accuracy());
        assertEquals(0.0, summaryNull.averageConfidence());
        assertTrue(summaryNull.results().isEmpty());

        EvaluationSummary summaryEmpty = evaluator.evaluate(List.of());
        assertNotNull(summaryEmpty);
        assertEquals(0, summaryEmpty.totalScenarios());
        assertEquals(0.0, summaryEmpty.accuracy());
        assertEquals(0.0, summaryEmpty.averageConfidence());
        assertTrue(summaryEmpty.results().isEmpty());

        // Test formatReport with null summary
        String nullReport = evaluator.formatReport(null);
        assertNotNull(nullReport);
        assertTrue(nullReport.contains("No evaluation summary available"));

        // Test formatReport with empty summary
        String emptyReport = evaluator.formatReport(summaryEmpty);
        assertNotNull(emptyReport);
        assertTrue(emptyReport.contains("INCIDENT INVESTIGATION EVALUATION REPORT"));
    }

    @Test
    @DisplayName("Format evaluation report output correctly")
    void testFormatReport() {
        String jsonResponse = """
                {
                  "rootCause": "Memory leak in garbage collection heap exhaustion",
                  "confidence": 0.89,
                  "evidence": ["High heap"],
                  "recommendedAction": "Restart"
                }
                """;
        LlmClient stubLlm = prompt -> jsonResponse;
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.0);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);
        IncidentEvaluator evaluator = new IncidentEvaluator(detector, agent);

        IncidentScenario scenario = createTestScenario(ScenarioType.MEMORY_LEAK, "Memory Leak Test", 100.0);
        EvaluationSummary summary = evaluator.evaluate(List.of(scenario));

        String report = evaluator.formatReport(summary);
        assertNotNull(report);
        assertTrue(report.contains("INCIDENT INVESTIGATION EVALUATION REPORT"));
        assertTrue(report.contains("Total Scenarios      : 1"));
        assertTrue(report.contains("Anomalies Detected   :"));
        assertTrue(report.contains("Root Causes Matched  : 1 / 1"));
        assertTrue(report.contains("Overall Accuracy     : 100.0%"));
        assertTrue(report.contains("Average Confidence   : 0.89"));
        assertTrue(report.contains("MEMORY_LEAK"));
    }

    @Test
    @DisplayName("Evaluate healthy scenario successfully")
    void testEvaluateHealthyScenario() {
        String jsonResponse = """
                {
                  "rootCause": "No incident detected; system operating normally.",
                  "confidence": 0.95,
                  "evidence": ["Stable metrics"],
                  "recommendedAction": "Monitor"
                }
                """;
        LlmClient stubLlm = prompt -> jsonResponse;
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.0);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);
        IncidentEvaluator evaluator = new IncidentEvaluator(detector, agent);

        IncidentScenario scenario = createTestScenario(ScenarioType.HEALTHY, "Healthy Test", 10.0);
        EvaluationSummary summary = evaluator.evaluate(List.of(scenario));

        assertEquals(1, summary.totalScenarios());
        assertEquals(1, summary.rootCauseMatchedCount());
        assertEquals(1.0, summary.accuracy());
        assertTrue(summary.results().get(0).rootCauseMatched());
        assertNull(summary.results().get(0).error());
    }
}
