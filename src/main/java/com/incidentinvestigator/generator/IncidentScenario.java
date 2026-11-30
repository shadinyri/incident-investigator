package com.incidentinvestigator.generator;

import java.util.List;

public record IncidentScenario(
        ScenarioType type,
        String name,
        String groundTruthCause,
        List<MetricPoint> metrics,
        List<LogEntry> logs
) {
}
