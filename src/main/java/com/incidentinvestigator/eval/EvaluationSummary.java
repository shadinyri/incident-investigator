package com.incidentinvestigator.eval;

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
        List<ScenarioEvalResult> results
) {
    public EvaluationSummary {
        Objects.requireNonNull(results, "results cannot be null");
        results = List.copyOf(results);
    }
}
