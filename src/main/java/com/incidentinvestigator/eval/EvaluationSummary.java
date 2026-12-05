package com.incidentinvestigator.eval;

import com.incidentinvestigator.generator.ScenarioType;

import java.util.List;
import java.util.Objects;

/**
 * Immutable aggregate summary of an evaluation run across multiple incident scenarios.
 */
public record EvaluationSummary(
        int totalScenarios,
        int anomaliesDetectedCount,
        int rootCauseMatchedCount,
        double accuracy,
        double averageConfidence,
        double falsePositiveRate,
        List<ScenarioEvalResult> results
) {
    public EvaluationSummary {
        Objects.requireNonNull(results, "results cannot be null");
        results = List.copyOf(results);
    }

    /**
     * Backward-compatible 6-parameter constructor without falsePositiveRate.
     */
    public EvaluationSummary(
            int totalScenarios,
            int anomaliesDetectedCount,
            int rootCauseMatchedCount,
            double accuracy,
            double averageConfidence,
            List<ScenarioEvalResult> results
    ) {
        this(
                totalScenarios,
                anomaliesDetectedCount,
                rootCauseMatchedCount,
                accuracy,
                averageConfidence,
                calculateFpr(results),
                results
        );
    }

    private static double calculateFpr(List<ScenarioEvalResult> results) {
        if (results == null || results.isEmpty()) {
            return 0.0;
        }
        long healthyCount = results.stream()
                .filter(r -> r.scenarioType() == ScenarioType.HEALTHY)
                .count();
        if (healthyCount == 0) {
            return 0.0;
        }
        long falsePositives = results.stream()
                .filter(r -> r.scenarioType() == ScenarioType.HEALTHY && !r.rootCauseMatched())
                .count();
        return (double) falsePositives / healthyCount;
    }
}
