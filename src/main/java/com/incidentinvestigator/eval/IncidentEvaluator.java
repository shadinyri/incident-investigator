package com.incidentinvestigator.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.incidentinvestigator.agent.InvestigationReport;
import com.incidentinvestigator.agent.InvestigatorAgent;
import com.incidentinvestigator.detector.Anomaly;
import com.incidentinvestigator.detector.RollingZScoreDetector;
import com.incidentinvestigator.generator.IncidentScenario;
import com.incidentinvestigator.generator.ScenarioType;
import com.incidentinvestigator.generator.SyntheticIncidentGenerator;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

/**
 * Evaluates the performance of the incident detector and agent across multiple scenarios.
 */
public class IncidentEvaluator {

    private final RollingZScoreDetector detector;
    private final InvestigatorAgent agent;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public IncidentEvaluator(RollingZScoreDetector detector, InvestigatorAgent agent) {
        this.detector = Objects.requireNonNull(detector, "detector cannot be null");
        this.agent = Objects.requireNonNull(agent, "agent cannot be null");
    }

    /**
     * Evaluates a list of incident scenarios.
     *
     * @param scenarios list of scenarios to evaluate
     * @return EvaluationSummary containing aggregate metrics and per-scenario results
     */
    public EvaluationSummary evaluate(List<IncidentScenario> scenarios) {
        return evaluate(scenarios, agent, "InvestigatorAgent", 0);
    }

    public EvaluationSummary evaluate(List<IncidentScenario> scenarios, InvestigatorAgent targetAgent, String investigatorName, int seed) {
        if (scenarios == null || scenarios.isEmpty()) {
            return new EvaluationSummary(0, 0, 0, 0.0, 0.0, 0.0, List.of());
        }

        List<ScenarioEvalResult> results = new ArrayList<>();
        int anomaliesDetectedCount = 0;
        int rootCauseMatchedCount = 0;
        double totalConfidence = 0.0;
        int evaluatedCount = 0;

        for (IncidentScenario scenario : scenarios) {
            long startTime = System.currentTimeMillis();
            int anomalyCount = 0;
            boolean matched = false;
            double confidence = 0.0;
            String predictedCause = "N/A";
            String errorMsg = null;

            try {
                List<Anomaly> anomalies = detector.detect(scenario.metrics());
                anomalyCount = anomalies != null ? anomalies.size() : 0;
                anomaliesDetectedCount += anomalyCount;

                InvestigationReport report = targetAgent.investigate(scenario, anomalies);
                predictedCause = report.rootCause();
                confidence = report.confidence();
                totalConfidence += confidence;

                matched = matchesRootCause(scenario.type(), predictedCause);
                if (matched) {
                    rootCauseMatchedCount++;
                }

            } catch (Exception e) {
                errorMsg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                predictedCause = "ERROR: " + errorMsg;
            }

            long latencyMs = System.currentTimeMillis() - startTime;
            evaluatedCount++;

            results.add(new ScenarioEvalResult(
                    seed,
                    investigatorName,
                    scenario.type(),
                    scenario.name(),
                    anomalyCount,
                    scenario.groundTruthCause(),
                    predictedCause,
                    matched,
                    confidence,
                    latencyMs,
                    errorMsg
            ));
        }

        double accuracy = scenarios.isEmpty() ? 0.0 : (double) rootCauseMatchedCount / scenarios.size();
        double averageConfidence = evaluatedCount == 0 ? 0.0 : totalConfidence / evaluatedCount;

        return new EvaluationSummary(
                scenarios.size(),
                anomaliesDetectedCount,
                rootCauseMatchedCount,
                accuracy,
                averageConfidence,
                results
        );
    }

    /**
     * Performs multi-seed evaluation across all ScenarioType values for the given investigator.
     */
    public EvaluationSummary evaluateMultiSeed(List<Integer> seeds, InvestigatorAgent targetAgent, String investigatorName, Path checkpointPath) {
        if (seeds == null || seeds.isEmpty()) {
            return new EvaluationSummary(0, 0, 0, 0.0, 0.0, 0.0, List.of());
        }

        Map<String, ScenarioEvalResult> completedRuns = new LinkedHashMap<>();
        if (checkpointPath != null && Files.exists(checkpointPath)) {
            try (BufferedReader reader = Files.newBufferedReader(checkpointPath)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.trim().isEmpty()) {
                        continue;
                    }
                    try {
                        ScenarioEvalResult res = objectMapper.readValue(line, ScenarioEvalResult.class);
                        if (res.error() == null) {
                            String key = res.seed() + "|" + res.scenarioType() + "|" + res.investigatorName();
                            completedRuns.put(key, res);
                        }
                    } catch (Exception ignored) {
                        // Ignore malformed lines
                    }
                }
            } catch (IOException e) {
                // Ignore read error
            }
        }

        List<ScenarioEvalResult> allResults = new ArrayList<>();
        List<IncidentScenario> scenariosToEvaluate = new ArrayList<>();
        List<ScenarioExecutionMeta> executionMetaList = new ArrayList<>();

        for (int seed : seeds) {
            SyntheticIncidentGenerator generator = new SyntheticIncidentGenerator(seed);
            for (ScenarioType type : ScenarioType.values()) {
                String key = seed + "|" + type + "|" + investigatorName;
                if (completedRuns.containsKey(key)) {
                    allResults.add(completedRuns.get(key));
                    continue;
                }

                IncidentScenario scenario = generator.generate(type);
                if (scenario != null) {
                    scenariosToEvaluate.add(scenario);
                    executionMetaList.add(new ScenarioExecutionMeta(seed, investigatorName));
                }
            }
        }

        if (!scenariosToEvaluate.isEmpty()) {
            for (int i = 0; i < scenariosToEvaluate.size(); i++) {
                IncidentScenario scenario = scenariosToEvaluate.get(i);
                ScenarioExecutionMeta meta = executionMetaList.get(i);

                List<IncidentScenario> singleList = List.of(scenario);
                EvaluationSummary singleSummary = evaluate(singleList, targetAgent, meta.investigatorName(), meta.seed());
                ScenarioEvalResult result = singleSummary.results().get(0);

                allResults.add(result);

                if (result.error() == null && checkpointPath != null) {
                    try {
                        if (checkpointPath.getParent() != null) {
                            Files.createDirectories(checkpointPath.getParent());
                        }
                        String jsonLine = objectMapper.writeValueAsString(result) + "\n";
                        Files.writeString(checkpointPath, jsonLine, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    } catch (IOException e) {
                        // ignore write error
                    }
                }
            }
        }

        return aggregateResults(allResults);
    }

    public EvaluationSummary evaluateMultiSeed(List<Integer> seeds) {
        return evaluateMultiSeed(seeds, agent, "InvestigatorAgent", null);
    }

    public EvaluationSummary evaluateMultiSeed(List<Integer> seeds, Path checkpointPath) {
        return evaluateMultiSeed(seeds, agent, "InvestigatorAgent", checkpointPath);
    }

    public EvaluationSummary evaluateRegexBaselineMultiSeed(List<Integer> seeds, Path checkpointPath) {
        RegexBaselineInvestigator baseline = new RegexBaselineInvestigator();
        InvestigatorAgent baselineAdapter = new InvestigatorAgent(prompt -> "") {
            @Override
            public InvestigationReport investigate(IncidentScenario scenario, List<Anomaly> anomalies) {
                return baseline.investigate(scenario, anomalies);
            }
        };
        return evaluateMultiSeed(seeds, baselineAdapter, "RegexBaselineInvestigator", checkpointPath);
    }

    private EvaluationSummary aggregateResults(List<ScenarioEvalResult> results) {
        if (results == null || results.isEmpty()) {
            return new EvaluationSummary(0, 0, 0, 0.0, 0.0, 0.0, List.of());
        }

        int totalScenarios = results.size();
        int anomaliesDetectedCount = results.stream().mapToInt(ScenarioEvalResult::anomalyCount).sum();
        int rootCauseMatchedCount = (int) results.stream().filter(ScenarioEvalResult::rootCauseMatched).count();
        double totalConfidence = results.stream().mapToDouble(ScenarioEvalResult::confidence).sum();
        double accuracy = (double) rootCauseMatchedCount / totalScenarios;
        double averageConfidence = totalScenarios == 0 ? 0.0 : totalConfidence / totalScenarios;

        return new EvaluationSummary(
                totalScenarios,
                anomaliesDetectedCount,
                rootCauseMatchedCount,
                accuracy,
                averageConfidence,
                results
        );
    }

    private record ScenarioExecutionMeta(int seed, String investigatorName) {}

    private boolean matchesRootCause(ScenarioType type, String predictedCause) {
        if (predictedCause == null) {
            return false;
        }
        String lower = predictedCause.toLowerCase();
        return switch (type) {
            case LATENCY_SPIKE -> lower.contains("auth") || lower.contains("timeout") || lower.contains("upstream") || lower.contains("retry") || lower.contains("latency");
            case MEMORY_LEAK -> lower.contains("memory") || lower.contains("leak") || lower.contains("filehandle") || lower.contains("heap") || lower.contains("exhaustion") || lower.contains("gc");
            case DB_POOL_EXHAUSTION -> lower.contains("database") || lower.contains("pool") || lower.contains("connection") || lower.contains("jdbc") || lower.contains("exhausted") || lower.contains("surge");
            case HEALTHY -> lower.contains("no incident") || lower.contains("normal") || lower.contains("healthy") || lower.contains("operating normally") || lower.contains("no anomaly") || lower.contains("no anomalies") || lower.contains("nominal");
        };
    }

    /**
     * Formats a clean side-by-side comparison table (Agentic LLM vs. Regex Baseline: Accuracy, FPR, Avg Latency ms).
     */
    public static String formatComparisonReport(EvaluationSummary agentSummary, EvaluationSummary baselineSummary) {
        if (agentSummary == null || baselineSummary == null) {
            return "Evaluation summaries must not be null for comparison report.";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("========================================================================================\n");
        sb.append("                       INVESTIGATOR PERFORMANCE COMPARISON REPORT                       \n");
        sb.append("========================================================================================\n");
        sb.append(String.format("%-22s | %-20s | %-20s | %-12s\n", "Metric", "Agentic LLM", "Regex Baseline", "Delta"));
        sb.append("----------------------------------------------------------------------------------------\n");

        double agentAcc = agentSummary.accuracy() * 100.0;
        double baselineAcc = baselineSummary.accuracy() * 100.0;
        sb.append(String.format("%-22s | %-18.1f%% | %-18.1f%% | %-+11.1f%%\n",
                "Accuracy", agentAcc, baselineAcc, agentAcc - baselineAcc));

        double agentFpr = agentSummary.falsePositiveRate() * 100.0;
        double baselineFpr = baselineSummary.falsePositiveRate() * 100.0;
        sb.append(String.format("%-22s | %-18.1f%% | %-18.1f%% | %-+11.1f%%\n",
                "False Positive Rate (FPR)", agentFpr, baselineFpr, agentFpr - baselineFpr));

        double agentAvgLat = agentSummary.results().isEmpty() ? 0.0 :
                agentSummary.results().stream().mapToLong(ScenarioEvalResult::latencyMs).average().orElse(0.0);
        double baselineAvgLat = baselineSummary.results().isEmpty() ? 0.0 :
                baselineSummary.results().stream().mapToLong(ScenarioEvalResult::latencyMs).average().orElse(0.0);
        sb.append(String.format("%-22s | %-17.1fms | %-17.1fms | %-+11.1fms\n",
                "Avg Latency", agentAvgLat, baselineAvgLat, agentAvgLat - baselineAvgLat));

        sb.append("----------------------------------------------------------------------------------------\n");
        sb.append(String.format("Total Scenarios Evaluated: Agent = %d, Baseline = %d\n",
                agentSummary.totalScenarios(), baselineSummary.totalScenarios()));
        sb.append("========================================================================================\n");
        return sb.toString();
    }

    /**
     * Formats an EvaluationSummary into a clean, readable text table report.
     *
     * @param summary the evaluation summary
     * @return formatted report string
     */
    public String formatReport(EvaluationSummary summary) {
        if (summary == null) {
            return "No evaluation summary available.";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("========================================================================================\n");
        sb.append("                              INCIDENT INVESTIGATION EVALUATION REPORT                  \n");
        sb.append("========================================================================================\n");
        sb.append(String.format("Total Scenarios      : %d\n", summary.totalScenarios()));
        sb.append(String.format("Anomalies Detected   : %d\n", summary.anomaliesDetectedCount()));
        sb.append(String.format("Root Causes Matched  : %d / %d\n", summary.rootCauseMatchedCount(), summary.totalScenarios()));
        sb.append(String.format("Overall Accuracy     : %.1f%%\n", summary.accuracy() * 100.0));
        sb.append(String.format("False Positive Rate  : %.1f%%\n", summary.falsePositiveRate() * 100.0));
        sb.append(String.format("Average Confidence   : %.2f\n", summary.averageConfidence()));
        sb.append("----------------------------------------------------------------------------------------\n");
        sb.append(String.format("%-22s | %-6s | %-8s | %-10s | %-10s | %-8s\n",
                "Scenario Type", "Anom", "Matched", "Conf", "Latency", "Status"));
        sb.append("----------------------------------------------------------------------------------------\n");

        for (ScenarioEvalResult r : summary.results()) {
            String status = r.error() != null ? "ERROR" : (r.rootCauseMatched() ? "SUCCESS" : "MISMATCH");
            sb.append(String.format("%-22s | %-6d | %-8s | %-10.2f | %-7dms | %-8s\n",
                    r.scenarioType(),
                    r.anomalyCount(),
                    r.rootCauseMatched() ? "YES" : "NO",
                    r.confidence(),
                    r.latencyMs(),
                    status
            ));
        }

        boolean hasErrors = summary.results().stream()
                .anyMatch(r -> r.error() != null && !r.error().trim().isEmpty());

        if (hasErrors) {
            sb.append("----------------------------------------------------------------------------------------\n");
            sb.append("Errors:\n");
            for (ScenarioEvalResult r : summary.results()) {
                if (r.error() != null && !r.error().trim().isEmpty()) {
                    sb.append(String.format("  - [%s] %s: %s\n", r.scenarioType(), r.scenarioName(), r.error()));
                }
            }
        }

        sb.append("========================================================================================\n");
        return sb.toString();
    }
}
