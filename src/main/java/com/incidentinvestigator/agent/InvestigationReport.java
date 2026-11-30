package com.incidentinvestigator.agent;

import java.util.List;
import java.util.Objects;

/**
 * Immutable record representing the structured result of an incident investigation.
 */
public record InvestigationReport(
        String rootCause,
        double confidence,
        List<String> evidence,
        String recommendedAction
) {
    public InvestigationReport {
        Objects.requireNonNull(rootCause, "rootCause cannot be null");
        Objects.requireNonNull(evidence, "evidence cannot be null");
        Objects.requireNonNull(recommendedAction, "recommendedAction cannot be null");
        // Defensively copy as an immutable list
        evidence = List.copyOf(evidence);
    }
}
