package com.incidentinvestigator.eval;

import com.incidentinvestigator.generator.ScenarioType;

import java.util.Objects;

/**
 * Immutable evaluation result for an individual incident scenario.
 */
public record ScenarioEvalResult(
        int seed,
        String investigatorName,
        ScenarioType scenarioType,
        String scenarioName,
        int anomalyCount,
        String expectedCause,
        String predictedCause,
        boolean rootCauseMatched,
        double confidence,
        long latencyMs,
        String error
) {
    public ScenarioEvalResult {
        Objects.requireNonNull(scenarioType, "scenarioType cannot be null");
        Objects.requireNonNull(scenarioName, "scenarioName cannot be null");
        Objects.requireNonNull(expectedCause, "expectedCause cannot be null");
        Objects.requireNonNull(predictedCause, "predictedCause cannot be null");
        if (investigatorName == null || investigatorName.isBlank()) {
            investigatorName = "InvestigatorAgent";
        }
    }

    /**
     * Backward-compatible constructor without seed and investigatorName.
     */
    public ScenarioEvalResult(
            ScenarioType scenarioType,
            String scenarioName,
            int anomalyCount,
            String expectedCause,
            String predictedCause,
            boolean rootCauseMatched,
            double confidence,
            long latencyMs,
            String error
    ) {
        this(0, "InvestigatorAgent", scenarioType, scenarioName, anomalyCount, expectedCause, predictedCause, rootCauseMatched, confidence, latencyMs, error);
    }
}
