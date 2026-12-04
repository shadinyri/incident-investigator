package com.incidentinvestigator.eval;

import com.incidentinvestigator.agent.InvestigationReport;
import com.incidentinvestigator.detector.Anomaly;
import com.incidentinvestigator.generator.DeploymentEvent;
import com.incidentinvestigator.generator.IncidentScenario;
import com.incidentinvestigator.generator.LogEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic baseline investigator that uses regex/keyword heuristics on anomalies,
 * logs, and deployments without using an LLM.
 * CRITICAL: Must NEVER read scenario.groundTruthCause() or scenario.type().
 */
public class RegexBaselineInvestigator {

    /**
     * Investigates an incident scenario and its detected anomalies using regex heuristics.
     *
     * @param scenario  the incident scenario (telemetry and logs)
     * @param anomalies the detected anomalies
     * @return structured InvestigationReport
     */
    public InvestigationReport investigate(IncidentScenario scenario, List<Anomaly> anomalies) {
        Objects.requireNonNull(scenario, "scenario cannot be null");

        List<Anomaly> nonNullAnomalies = anomalies != null ? anomalies : List.of();
        List<LogEntry> logs = scenario.logs() != null ? scenario.logs() : List.of();
        List<DeploymentEvent> deployments = scenario.deployments() != null ? scenario.deployments() : List.of();

        // 1. Check if healthy / no anomalies and no error/warn logs
        boolean hasErrorOrWarnLogs = logs.stream()
                .anyMatch(l -> "ERROR".equalsIgnoreCase(l.level()) || "WARN".equalsIgnoreCase(l.level()));

        boolean hasLogIncidentKeywords = logs.stream()
                .anyMatch(l -> {
                    String msg = l.message() != null ? l.message().toLowerCase() : "";
                    return msg.contains("timeout") || msg.contains("auth") || msg.contains("upstream") || msg.contains("retry") ||
                           msg.contains("memory") || msg.contains("leak") || msg.contains("heap") || msg.contains("gc") ||
                           msg.contains("connection") || msg.contains("pool") || msg.contains("jdbc") || msg.contains("exhausted") || msg.contains("surge");
                });

        if (!hasErrorOrWarnLogs && !hasLogIncidentKeywords) {
            return new InvestigationReport(
                    "No incident detected; system operating normally.",
                    0.95,
                    List.of("No error or warning logs found", "No incident keywords observed in logs"),
                    "Continue normal monitoring."
            );
        }

        // 2. Keyword/Regex heuristic analysis
        StringBuilder rootCauseBuilder = new StringBuilder();
        List<String> evidence = new ArrayList<>();
        String recommendedAction = "Investigate system telemetry and check service health.";

        for (Anomaly a : nonNullAnomalies) {
            evidence.add(String.format("Anomaly in metric %s at %s with value %.2f (Z-Score: %.2f)",
                    a.metricName(), a.timestamp(), a.value(), a.zScore()));
        }

        for (LogEntry l : logs) {
            if ("ERROR".equalsIgnoreCase(l.level()) || "WARN".equalsIgnoreCase(l.level())) {
                evidence.add(String.format("Log [%s] %s: %s", l.level(), l.source(), l.message()));
            }
        }

        for (DeploymentEvent d : deployments) {
            evidence.add(String.format("Recent deployment of %s version %s: %s", d.service(), d.version(), d.description()));
        }

        String combinedText = evidence.toString().toLowerCase();

        if (combinedText.contains("timeout") || combinedText.contains("auth") || combinedText.contains("upstream") || combinedText.contains("retry") || combinedText.contains("latency")) {
            rootCauseBuilder.append("Upstream timeout or authentication latency issue");
            recommendedAction = "Check upstream service health and network connectivity.";
        } else if (combinedText.contains("memory") || combinedText.contains("leak") || combinedText.contains("filehandle") || combinedText.contains("heap") || combinedText.contains("gc")) {
            rootCauseBuilder.append("Memory leak or heap exhaustion issue");
            recommendedAction = "Analyze heap dump and restart service if necessary.";
        } else if (combinedText.contains("connection") || combinedText.contains("pool") || combinedText.contains("jdbc") || combinedText.contains("exhausted") || combinedText.contains("surge")) {
            rootCauseBuilder.append("Database connection pool exhaustion");
            recommendedAction = "Scale up database connection pool size or investigate connection leaks.";
        } else {
            rootCauseBuilder.append("System anomaly detected via metrics and logs");
        }

        double confidence = nonNullAnomalies.isEmpty() ? 0.70 : Math.min(0.95, 0.60 + nonNullAnomalies.size() * 0.1);

        return new InvestigationReport(
                rootCauseBuilder.toString(),
                confidence,
                evidence,
                recommendedAction
        );
    }
}
