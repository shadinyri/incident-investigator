package com.incidentinvestigator.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.incidentinvestigator.detector.Anomaly;
import com.incidentinvestigator.generator.IncidentScenario;
import com.incidentinvestigator.generator.LogEntry;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Autonomous investigation agent that analyzes incidents using an LlmClient.
 */
public class InvestigatorAgent {

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;

    public InvestigatorAgent(LlmClient llmClient) {
        this.llmClient = Objects.requireNonNull(llmClient, "llmClient cannot be null");
        this.objectMapper = new ObjectMapper();
    }

    /**
     * Investigates an incident scenario and its detected anomalies, returning a structured report.
     *
     * @param scenario  the incident scenario (telemetry and logs)
     * @param anomalies the detected anomalies
     * @return structured InvestigationReport
     */
    public InvestigationReport investigate(IncidentScenario scenario, List<Anomaly> anomalies) {
        if (anomalies == null || anomalies.isEmpty()) {
            return new InvestigationReport(
                    "No anomalies detected",
                    1.0,
                    List.of("No anomalous metrics observed."),
                    "No action required."
            );
        }

        Objects.requireNonNull(scenario, "scenario cannot be null");

        // Correlate logs: WARN/ERROR or within 15 seconds of any anomaly timestamp
        List<LogEntry> correlatedLogs = correlateLogs(scenario.logs(), anomalies);

        // Build prompt (CRITICAL: Do NOT include scenario.groundTruthCause() or scenario.scenarioType())
        String prompt = buildPrompt(anomalies, correlatedLogs);

        // Call LLM client
        String rawResponse = llmClient.generate(prompt);

        // Parse and validate response
        return parseAndValidateResponse(rawResponse);
    }

    private List<LogEntry> correlateLogs(List<LogEntry> allLogs, List<Anomaly> anomalies) {
        if (allLogs == null || allLogs.isEmpty()) {
            return List.of();
        }

        return allLogs.stream().filter(log -> {
            boolean isWarnOrError = "WARN".equalsIgnoreCase(log.level()) || "ERROR".equalsIgnoreCase(log.level());
            boolean isNearAnomaly = anomalies.stream().anyMatch(anomaly -> {
                if (log.timestamp() == null || anomaly.timestamp() == null) {
                    return false;
                }
                long diffSeconds = Math.abs(Duration.between(log.timestamp(), anomaly.timestamp()).toSeconds());
                return diffSeconds <= 15;
            });
            return isWarnOrError || isNearAnomaly;
        }).collect(Collectors.toList());
    }

    private String buildPrompt(List<Anomaly> anomalies, List<LogEntry> correlatedLogs) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are an expert Site Reliability Engineer (SRE) investigating an IT incident.\n");
        sb.append("Analyze the following detected metric anomalies and correlated log entries to determine the root cause, confidence score, evidence, and recommended action.\n\n");

        sb.append("### Detected Anomalies:\n");
        for (Anomaly a : anomalies) {
            sb.append(String.format("- Metric: %s, Value: %.2f, Z-Score: %.2f, Timestamp: %s\n",
                    a.metricName(), a.value(), a.zScore(), a.timestamp()));
        }

        sb.append("\n### Correlated Log Entries:\n");
        if (correlatedLogs.isEmpty()) {
            sb.append("- (No correlated log entries found)\n");
        } else {
            for (LogEntry l : correlatedLogs) {
                sb.append(String.format("- [%s] [%s] %s: %s\n",
                        l.timestamp(), l.level(), l.source(), l.message()));
            }
        }

        sb.append("\nInstructions:\n");
        sb.append("Return ONLY raw JSON matching this exact structure without any markdown code block formatting (e.g., no ```json):\n");
        sb.append("{\n");
        sb.append("  \"rootCause\": \"Detailed technical explanation of root cause\",\n");
        sb.append("  \"confidence\": 0.95,\n");
        sb.append("  \"evidence\": [\"Evidence point 1\", \"Evidence point 2\"],\n");
        sb.append("  \"recommendedAction\": \"Actionable remediation step\"\n");
        sb.append("}\n");

        return sb.toString();
    }

    private InvestigationReport parseAndValidateResponse(String rawResponse) {
        if (rawResponse == null || rawResponse.trim().isEmpty()) {
            throw new LlmClientException("LLM response is empty or null.");
        }

        // Strip markdown code fences if present
        String cleanedJson = rawResponse.trim();
        if (cleanedJson.startsWith("```")) {
            int firstNewline = cleanedJson.indexOf('\n');
            if (firstNewline != -1) {
                cleanedJson = cleanedJson.substring(firstNewline + 1);
            }
            if (cleanedJson.endsWith("```")) {
                cleanedJson = cleanedJson.substring(0, cleanedJson.length() - 3);
            }
            cleanedJson = cleanedJson.trim();
        }

        try {
            JsonNode root = objectMapper.readTree(cleanedJson);

            if (!root.has("rootCause") || !root.has("confidence") || !root.has("evidence") || !root.has("recommendedAction")) {
                throw new LlmClientException("Invalid InvestigationReport JSON: missing required fields. Response: " + rawResponse);
            }

            String rootCause = root.get("rootCause").asText();
            double confidence = root.get("confidence").asDouble();
            JsonNode evidenceNode = root.get("evidence");
            String recommendedAction = root.get("recommendedAction").asText();

            if (rootCause == null || rootCause.trim().isEmpty()) {
                throw new LlmClientException("Invalid InvestigationReport: 'rootCause' cannot be blank.");
            }
            if (recommendedAction == null || recommendedAction.trim().isEmpty()) {
                throw new LlmClientException("Invalid InvestigationReport: 'recommendedAction' cannot be blank.");
            }
            if (confidence < 0.0 || confidence > 1.0) {
                throw new LlmClientException("Invalid InvestigationReport: 'confidence' must be between 0.0 and 1.0, got: " + confidence);
            }
            if (evidenceNode == null || !evidenceNode.isArray()) {
                throw new LlmClientException("Invalid InvestigationReport: 'evidence' must be a JSON array.");
            }

            List<String> evidenceList = new ArrayList<>();
            for (JsonNode node : evidenceNode) {
                evidenceList.add(node.asText());
            }

            return new InvestigationReport(rootCause.trim(), confidence, evidenceList, recommendedAction.trim());

        } catch (LlmClientException e) {
            throw e;
        } catch (Exception e) {
            throw new LlmClientException("Failed to parse InvestigationReport JSON from LLM response: " + rawResponse, e);
        }
    }
}
