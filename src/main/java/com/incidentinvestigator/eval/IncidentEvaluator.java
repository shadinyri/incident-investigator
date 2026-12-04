package com.incidentinvestigator.eval;

import com.incidentinvestigator.agent.InvestigationReport;
import com.incidentinvestigator.agent.InvestigatorAgent;
import com.incidentinvestigator.detector.Anomaly;
import com.incidentinvestigator.detector.RollingZScoreDetector;
import com.incidentinvestigator.generator.IncidentScenario;
import com.incidentinvestigator.generator.ScenarioType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Evaluates the performance of the incident detector and agent across multiple scenarios.
 */
public class IncidentEvaluator {

    private final RollingZScoreDetector detector;
    private final InvestigatorAgent agent;

    public IncidentEvaluator(RollingZScoreDetector detector, InvestigatorAgent agent) {
        this.detector = Objects.requireNonNull(detector, "detector cannot be null");
        this.agent = Objects.requireNonNull(agent, "agent cannot be null");
    }

    /**
     * Evaluates a list of incident scenarios.
     *
     * @param scenarios list of scenarios to evaluate
     * @return EvaluationSummary containing aggregate metrics and per-scenario results
     */
    public EvaluationSummary evaluate(List<IncidentScenario> scenarios) {
        if (scenarios == null || scenarios.isEmpty()) {
            return new EvaluationSummary(0, 0, 0, 0.0, 0.0, List.of());
        }

        List<ScenarioEvalResult> results = new ArrayList<>();
        int anomaliesDetectedCount = 0;
        int rootCauseMatchedCount = 0;
        double totalConfidence = 0.0;
        int evaluatedCount = 0;

        for (IncidentScenario scenario : scenarios) {
            long startTime = System.currentTimeMillis();
            int anomalyCount = 0;
            boolean matched = false;
            double confidence = 0.0;
            String predictedCause = "N/A";
            String errorMsg = null;

            try {
                // 1. Detect anomalies
                List<Anomaly> anomalies = detector.detect(scenario.metrics());
                anomalyCount = anomalies != null ? anomalies.size() : 0;
                anomaliesDetectedCount += anomalyCount;

                // 2. Investigate using agent
                InvestigationReport report = agent.investigate(scenario, anomalies);
                predictedCause = report.rootCause();
                confidence = report.confidence();
                totalConfidence += confidence;

                // 3. Evaluate root cause match
                matched = matchesRootCause(scenario.type(), predictedCause);
                if (matched) {
                    rootCauseMatchedCount++;
                }

            } catch (Exception e) {
                errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                predictedCause = "ERROR: " + errorMsg;
            }

            long latencyMs = System.currentTimeMillis() - startTime;
            evaluatedCount++;

            results.add(new ScenarioEvalResult(
                    scenario.type(),
                    scenario.name(),
                    anomalyCount,
                    scenario.groundTruthCause(),
                    predictedCause,
                    matched,
                    confidence,
                    latencyMs,
                    errorMsg
            ));
        }

        double accuracy = scenarios.isEmpty() ? 0.0 : (double) rootCauseMatchedCount / scenarios.size();
        double averageConfidence = evaluatedCount == 0 ? 0.0 : totalConfidence / evaluatedCount;

        return new EvaluationSummary(
                scenarios.size(),
                anomaliesDetectedCount,
                rootCauseMatchedCount,
                accuracy,
                averageConfidence,
                results
        );
    }

    private boolean matchesRootCause(ScenarioType type, String predictedCause) {
        if (predictedCause == null) {
            return false;
        }
        String lower = predictedCause.toLowerCase();
        return switch (type) {
            case LATENCY_SPIKE -> lower.contains("auth") || lower.contains("timeout") || lower.contains("upstream") || lower.contains("retry") || lower.contains("latency");
            case MEMORY_LEAK -> lower.contains("memory") || lower.contains("leak") || lower.contains("filehandle") || lower.contains("heap") || lower.contains("exhaustion") || lower.contains("gc");
            case DB_POOL_EXHAUSTION -> lower.contains("database") || lower.contains("pool") || lower.contains("connection") || lower.contains("jdbc") || lower.contains("exhausted") || lower.contains("surge");
            case HEALTHY -> lower.contains("no incident") || lower.contains("normal") || lower.contains("healthy") || lower.contains("operating normally") || lower.contains("no anomaly") || lower.contains("no anomalies") || lower.contains("nominal");
        };
    }

    /**
     * Formats an EvaluationSummary into a clean, readable text table report.
     *
     * @param summary the evaluation summary
     * @return formatted report string
     */
    public String formatReport(EvaluationSummary summary) {
        if (summary == null) {
            return "No evaluation summary available.";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("========================================================================================\n");
        sb.append("                              INCIDENT INVESTIGATION EVALUATION REPORT                  \n");
        sb.append("========================================================================================\n");
        sb.append(String.format("Total Scenarios      : %d\n", summary.totalScenarios()));
        sb.append(String.format("Anomalies Detected   : %d\n", summary.anomaliesDetectedCount()));
        sb.append(String.format("Root Causes Matched  : %d / %d\n", summary.rootCauseMatchedCount(), summary.totalScenarios()));
        sb.append(String.format("Overall Accuracy     : %.1f%%\n", summary.accuracy() * 100.0));
        sb.append(String.format("Average Confidence   : %.2f\n", summary.averageConfidence()));
        sb.append("----------------------------------------------------------------------------------------\n");
        sb.append(String.format("%-22s | %-6s | %-8s | %-10s | %-10s | %-8s\n",
                "Scenario Type", "Anom", "Matched", "Conf", "Latency", "Status"));
        sb.append("----------------------------------------------------------------------------------------\n");

        for (ScenarioEvalResult r : summary.results()) {
            String status = r.error() != null ? "ERROR" : (r.rootCauseMatched() ? "SUCCESS" : "MISMATCH");
            sb.append(String.format("%-22s | %-6d | %-8s | %-10.2f | %-7dms | %-8s\n",
                    r.scenarioType(),
                    r.anomalyCount(),
                    r.rootCauseMatched() ? "YES" : "NO",
                    r.confidence(),
                    r.latencyMs(),
                    status
            ));
        }

        boolean hasErrors = summary.results().stream()
                .anyMatch(r -> r.error() != null && !r.error().trim().isEmpty());

        if (hasErrors) {
            sb.append("----------------------------------------------------------------------------------------\n");
            sb.append("Errors:\n");
            for (ScenarioEvalResult r : summary.results()) {
                if (r.error() != null && !r.error().trim().isEmpty()) {
                    sb.append(String.format("  - [%s] %s: %s\n", r.scenarioType(), r.scenarioName(), r.error()));
                }
            }
        }

        sb.append("========================================================================================\n");
        return sb.toString();
    }
}
