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
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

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

    @Test
    @DisplayName("Checkpoint resume skips already-completed runs and does not increase LLM call count")
    void testCheckpointResumeWithTempDir(@TempDir Path tempDir) {
        Path checkpointFile = tempDir.resolve("checkpoint.jsonl");
        AtomicInteger callCount = new AtomicInteger(0);
        LlmClient stubLlm = prompt -> {
            callCount.incrementAndGet();
            return """
                    {
                      "rootCause": "Database timeout",
                      "confidence": 0.90,
                      "evidence": ["Timeout"],
                      "recommendedAction": "Retry"
                    }
                    """;
        };

        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.0);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);
        IncidentEvaluator evaluator = new IncidentEvaluator(detector, agent);

        List<Integer> seeds = List.of(42);
        EvaluationSummary summary1 = evaluator.evaluateMultiSeed(seeds, agent, "InvestigatorAgent", checkpointFile);
        int callsAfterFirstRun = callCount.get();
        assertTrue(callsAfterFirstRun > 0, "Should have made LLM calls on first run");

        EvaluationSummary summary2 = evaluator.evaluateMultiSeed(seeds, agent, "InvestigatorAgent", checkpointFile);
        int callsAfterResume = callCount.get();

        assertEquals(callsAfterFirstRun, callsAfterResume, "Call count should not increase on resume");
        assertEquals(summary1.totalScenarios(), summary2.totalScenarios());
    }

    @Test
    @DisplayName("Failed run with error is not skipped on resume")
    void testFailedRunCheckpointExclusion(@TempDir Path tempDir) {
        Path checkpointFile = tempDir.resolve("checkpoint.jsonl");
        AtomicInteger callCount = new AtomicInteger(0);
        LlmClient stubLlm = prompt -> {
            int current = callCount.incrementAndGet();
            if (current == 1) {
                throw new LlmClientException("Temporary failure");
            }
            return """
                    {
                      "rootCause": "Database timeout",
                      "confidence": 0.90,
                      "evidence": ["Timeout"],
                      "recommendedAction": "Retry"
                    }
                    """;
        };

        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.0);
        InvestigatorAgent agent = new InvestigatorAgent(stubLlm);
        IncidentEvaluator evaluator = new IncidentEvaluator(detector, agent);

        List<Integer> seeds = List.of(100);
        EvaluationSummary summary1 = evaluator.evaluateMultiSeed(seeds, agent, "InvestigatorAgent", checkpointFile);
        int callsAfterFirst = callCount.get();

        EvaluationSummary summary2 = evaluator.evaluateMultiSeed(seeds, agent, "InvestigatorAgent", checkpointFile);
        int callsAfterSecond = callCount.get();

        assertTrue(callsAfterSecond > callsAfterFirst, "Failed runs should not be skipped; LLM should be called again");
    }

    @Test
    @DisplayName("False Positive Rate calculation handles 0 healthy scenarios and non-zero healthy scenarios")
    void testFalsePositiveRateCalculation() {
        // Case A: 0 healthy scenarios -> FPR should be 0.0 (not NaN)
        ScenarioEvalResult nonHealthyResult = new ScenarioEvalResult(
                1, "InvestigatorAgent", ScenarioType.LATENCY_SPIKE, "Latency",
                1, "Cause", "Wrong Cause", false, 0.8, 10L, null
        );
        EvaluationSummary summaryZeroHealthy = new EvaluationSummary(
                1, 1, 0, 0.0, 0.8, List.of(nonHealthyResult)
        );
        assertEquals(0.0, summaryZeroHealthy.falsePositiveRate());

        // Case B: Non-zero healthy scenarios (1 false positive out of 2 healthy scenarios = 0.5)
        ScenarioEvalResult healthySuccess = new ScenarioEvalResult(
                1, "InvestigatorAgent", ScenarioType.HEALTHY, "Healthy1",
                0, "Normal", "System operating normally", true, 0.9, 10L, null
        );
        ScenarioEvalResult healthyFalsePositive = new ScenarioEvalResult(
                1, "InvestigatorAgent", ScenarioType.HEALTHY, "Healthy2",
                1, "Normal", "Unexpected anomaly detected", false, 0.7, 10L, null
        );
        EvaluationSummary summaryFpr = new EvaluationSummary(
                2, 1, 1, 0.5, 0.8, List.of(healthySuccess, healthyFalsePositive)
        );
        assertEquals(0.5, summaryFpr.falsePositiveRate(), 0.001);
    }

    @Test
    @DisplayName("Side-by-side comparison report formats correctly with Agent and Baseline metrics")
    void testSideBySideComparisonReport() {
        ScenarioEvalResult r1 = new ScenarioEvalResult(
                1, "InvestigatorAgent", ScenarioType.LATENCY_SPIKE, "Lat", 1, "Cause", "Database timeout", true, 0.9, 15L, null
        );
        EvaluationSummary agentSummary = new EvaluationSummary(1, 1, 1, 1.0, 0.9, List.of(r1));

        ScenarioEvalResult r2 = new ScenarioEvalResult(
                1, "RegexBaselineInvestigator", ScenarioType.LATENCY_SPIKE, "Lat", 1, "Cause", "Wrong", false, 0.0, 5L, null
        );
        EvaluationSummary baselineSummary = new EvaluationSummary(1, 1, 0, 0.0, 0.0, List.of(r2));

        String report = IncidentEvaluator.formatComparisonReport(agentSummary, baselineSummary);
        assertNotNull(report);
        assertTrue(report.contains("INVESTIGATOR PERFORMANCE COMPARISON REPORT"));
        assertTrue(report.contains("Accuracy"));
        assertTrue(report.contains("False Positive Rate (FPR)"));
        assertTrue(report.contains("Avg Latency"));
        assertTrue(report.contains("Agentic LLM"));
        assertTrue(report.contains("Regex Baseline"));
    }
}
