package com.incidentinvestigator.eval;

import com.incidentinvestigator.generator.ScenarioType;

import java.util.Objects;

/**
 * Immutable evaluation result for an individual incident scenario.
 */
public record ScenarioEvalResult(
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
    }
}
