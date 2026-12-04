package com.incidentinvestigator.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.incidentinvestigator.detector.Anomaly;
import com.incidentinvestigator.generator.DeploymentEvent;
import com.incidentinvestigator.generator.IncidentScenario;
import com.incidentinvestigator.generator.LogEntry;
import com.incidentinvestigator.generator.MetricPoint;
import com.incidentinvestigator.generator.ScenarioType;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Autonomous investigation agent that analyzes incidents using an LlmClient.
 */
public class InvestigatorAgent {

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;

    private static final List<ToolDefinition> TOOL_DEFINITIONS = List.of(
            new ToolDefinition(
                    "queryLogs",
                    "Query log entries for a given service and time range",
                    Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "service", Map.of("type", "string", "description", "Service name"),
                                    "from", Map.of("type", "string", "description", "Start timestamp (ISO-8601)"),
                                    "to", Map.of("type", "string", "description", "End timestamp (ISO-8601)")
                            )
                    )
            ),
            new ToolDefinition(
                    "getMetrics",
                    "Get metric data points for a given metric name and time window",
                    Map.of(
                            "type", "object",
                            "properties", Map.of(
                                    "metric", Map.of("type", "string", "description", "Metric name"),
                                    "window", Map.of("type", "string", "description", "Time window")
                            )
                    )
            ),
            new ToolDefinition(
                    "recentDeployments",
                    "Get recent deployment events",
                    Map.of(
                            "type", "object",
                            "properties", Map.of()
                    )
            )
    );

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
        validateNoLeakage(scenario, prompt);

        List<LlmMessage> messages = new ArrayList<>();
        messages.add(new LlmMessage("user", prompt));

        int maxSteps = 6;
        for (int step = 1; step <= maxSteps; step++) {
            LlmResponse response = llmClient.generate(messages, TOOL_DEFINITIONS);

            if (response == null) {
                throw new LlmClientException("LLM response is null.");
            }

            List<ToolCall> toolCalls = response.toolCalls();
            if (toolCalls != null && !toolCalls.isEmpty()) {
                if (step == maxSteps) {
                    throw new LlmClientException("Max tool-calling steps (6) exceeded");
                }

                messages.add(new LlmMessage("assistant", response.text(), toolCalls));

                List<ToolResult> toolResults = new ArrayList<>();
                for (ToolCall call : toolCalls) {
                    String resultContent;
                    try {
                        resultContent = executeTool(scenario, call);
                    } catch (Exception e) {
                        resultContent = "Error executing tool '" + call.name() + "': " + e.getMessage();
                    }
                    toolResults.add(new ToolResult(call.id(), call.name(), resultContent));
                }
                messages.add(new LlmMessage("tool", toolResults));
            } else {
                String text = response.text();
                if (text == null || text.trim().isEmpty()) {
                    if (step == maxSteps) {
                        throw new LlmClientException("Max tool-calling steps (6) exceeded");
                    }
                    continue;
                }
                return parseAndValidateResponse(text);
            }
        }

        throw new LlmClientException("Max tool-calling steps (6) exceeded");
    }

    private String executeTool(IncidentScenario scenario, ToolCall call) {
        String name = call.name();
        if (name == null) {
            return "Error: Tool name cannot be null";
        }

        Map<String, Object> args = call.arguments() != null ? call.arguments() : Map.of();

        switch (name) {
            case "queryLogs": {
                String service = (String) args.get("service");
                String fromStr = (String) args.get("from");
                String toStr = (String) args.get("to");

                Instant from = null;
                Instant to = null;
                try {
                    if (fromStr != null && !fromStr.trim().isEmpty()) {
                        from = Instant.parse(fromStr);
                    }
                    if (toStr != null && !toStr.trim().isEmpty()) {
                        to = Instant.parse(toStr);
                    }
                } catch (DateTimeParseException e) {
                    return "Error: Malformed arguments for 'queryLogs': invalid ISO-8601 timestamp format: " + e.getMessage();
                } catch (Exception e) {
                    return "Error: Malformed arguments for 'queryLogs': " + e.getMessage();
                }

                List<LogEntry> logs = scenario.logs();
                if (logs == null) {
                    logs = List.of();
                }

                Instant finalFrom = from;
                Instant finalTo = to;
                List<LogEntry> filtered = logs.stream().filter(log -> {
                    if (service != null && !service.trim().isEmpty()) {
                        if (log.source() == null || !log.source().equalsIgnoreCase(service.trim())) {
                            return false;
                        }
                    }
                    if (finalFrom != null && log.timestamp() != null) {
                        if (log.timestamp().isBefore(finalFrom)) {
                            return false;
                        }
                    }
                    if (finalTo != null && log.timestamp() != null) {
                        if (log.timestamp().isAfter(finalTo)) {
                            return false;
                        }
                    }
                    return true;
                }).collect(Collectors.toList());

                StringBuilder sb = new StringBuilder();
                sb.append("Found ").append(filtered.size()).append(" log entries:\n");
                for (LogEntry l : filtered) {
                    sb.append(String.format("- [%s] [%s] %s: %s\n", l.timestamp(), l.level(), l.source(), l.message()));
                }
                String result = sb.toString();
                validateNoLeakage(scenario, result);
                return result;
            }
            case "getMetrics": {
                String metricName = (String) args.get("metric");
                List<MetricPoint> metrics = scenario.metrics();
                if (metrics == null) {
                    metrics = List.of();
                }

                List<MetricPoint> filtered = metrics.stream().filter(m -> {
                    if (metricName != null && !metricName.trim().isEmpty()) {
                        return m.name() != null && m.name().toLowerCase().contains(metricName.trim().toLowerCase());
                    }
                    return true;
                }).collect(Collectors.toList());

                StringBuilder sb = new StringBuilder();
                sb.append("Found ").append(filtered.size()).append(" metric points:\n");
                for (MetricPoint mp : filtered) {
                    sb.append(String.format("- Metric: %s, Timestamp: %s, Value: %.2f\n", mp.name(), mp.timestamp(), mp.value()));
                }
                String result = sb.toString();
                validateNoLeakage(scenario, result);
                return result;
            }
            case "recentDeployments": {
                List<DeploymentEvent> deployments = scenario.deployments();
                if (deployments == null) {
                    deployments = List.of();
                }

                StringBuilder sb = new StringBuilder();
                sb.append("Found ").append(deployments.size()).append(" deployment events:\n");
                for (DeploymentEvent d : deployments) {
                    sb.append(String.format("- [%s] Service: %s, Version: %s, Description: %s\n",
                            d.timestamp(), d.service(), d.version(), d.description()));
                }
                String result = sb.toString();
                validateNoLeakage(scenario, result);
                return result;
            }
            default:
                return "Error: Unknown tool '" + name + "'";
        }
    }

    private void validateNoLeakage(IncidentScenario scenario, String content) {
        if (scenario == null || content == null) {
            return;
        }
        String groundTruth = scenario.groundTruthCause();
        if (groundTruth != null && !groundTruth.isEmpty() && content.contains(groundTruth)) {
            throw new LlmClientException("Data integrity violation: leaked groundTruthCause");
        }
        ScenarioType type = scenario.type();
        if (type != null && content.contains(type.name())) {
            throw new LlmClientException("Data integrity violation: leaked scenarioType");
        }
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

