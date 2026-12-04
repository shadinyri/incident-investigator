package com.incidentinvestigator.generator;

import java.util.List;

public record IncidentScenario(
        ScenarioType type,
        String name,
        String groundTruthCause,
        List<MetricPoint> metrics,
        List<LogEntry> logs,
        List<DeploymentEvent> deployments
) {
    public IncidentScenario(
            ScenarioType type,
            String name,
            String groundTruthCause,
            List<MetricPoint> metrics,
            List<LogEntry> logs
    ) {
        this(type, name, groundTruthCause, metrics, logs, List.of());
    }
}
