package com.incidentinvestigator;

import com.incidentinvestigator.agent.GeminiClient;
import com.incidentinvestigator.agent.InvestigatorAgent;
import com.incidentinvestigator.agent.LlmClientException;
import com.incidentinvestigator.detector.RollingZScoreDetector;
import com.incidentinvestigator.eval.EvaluationSummary;
import com.incidentinvestigator.eval.IncidentEvaluator;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Main application entry point for running the multi-seed Incident Investigator benchmark.
 */
public class Main {

    public static void main(String[] args) {
        int seedCount = 3;
        if (args.length > 0) {
            try {
                seedCount = Math.max(1, Integer.parseInt(args[0]));
            } catch (NumberFormatException e) {
                System.err.println("Invalid seed count '" + args[0] + "', defaulting to 3.");
            }
        }

        List<Integer> seeds = IntStream.rangeClosed(1, seedCount).boxed().toList();
        Path checkpointPath = Path.of("benchmark_checkpoint.jsonl");

        System.out.println("Initializing Incident Investigator Benchmark...");
        System.out.println("Seeds: " + seeds + " | Checkpoint: " + checkpointPath.toAbsolutePath());

        GeminiClient geminiClient;
        try {
            geminiClient = new GeminiClient();
        } catch (LlmClientException e) {
            System.err.println("Error initializing GeminiClient: " + e.getMessage());
            System.err.println("Please set the GEMINI_API_KEY environment variable before running live evaluation.");
            return;
        }

        RollingZScoreDetector detector = new RollingZScoreDetector(10, 2.0);
        InvestigatorAgent agent = new InvestigatorAgent(geminiClient);
        IncidentEvaluator evaluator = new IncidentEvaluator(detector, agent);

        System.out.println("\nRunning Agentic LLM evaluation...");
        EvaluationSummary agentSummary = evaluator.evaluateMultiSeed(seeds, checkpointPath);

        System.out.println("\nRunning Regex Baseline evaluation...");
        EvaluationSummary baselineSummary = evaluator.evaluateRegexBaselineMultiSeed(seeds, checkpointPath);

        System.out.println(evaluator.formatReport(agentSummary));
        System.out.println("\n" + IncidentEvaluator.formatComparisonReport(agentSummary, baselineSummary));
    }
}
