package com.incidentinvestigator;

import com.incidentinvestigator.agent.GeminiClient;
import com.incidentinvestigator.agent.InvestigatorAgent;
import com.incidentinvestigator.agent.LlmClientException;
import com.incidentinvestigator.detector.RollingZScoreDetector;
import com.incidentinvestigator.eval.EvaluationSummary;
import com.incidentinvestigator.eval.IncidentEvaluator;
import com.incidentinvestigator.generator.IncidentScenario;
import com.incidentinvestigator.generator.ScenarioType;
import com.incidentinvestigator.generator.SyntheticIncidentGenerator;

import java.util.List;

/**
 * Main application entry point for the Incident Investigator system.
 * Instantiates components, generates synthetic incident scenarios, runs evaluation, and prints the report.
 */
public class Main {

    public static void main(String[] args) {
        System.out.println("Initializing Incident Investigator...");

        // 1. Instantiate GeminiClient (requires GEMINI_API_KEY environment variable)
        GeminiClient geminiClient;
        try {
            geminiClient = new GeminiClient();
        } catch (LlmClientException e) {
            System.err.println("Error initializing GeminiClient: " + e.getMessage());
            System.err.println("Please set the GEMINI_API_KEY environment variable before running evaluation against the live Gemini API.");
            return;
        }

        // 2. Instantiate detector, agent, and evaluator
        RollingZScoreDetector detector = new RollingZScoreDetector(10, 2.0);
        InvestigatorAgent agent = new InvestigatorAgent(geminiClient);
        IncidentEvaluator evaluator = new IncidentEvaluator(detector, agent);

        // 3. Generate all 3 scenarios from SyntheticIncidentGenerator with fixed seeds
        SyntheticIncidentGenerator generator = new SyntheticIncidentGenerator(42L);
        List<IncidentScenario> scenarios = List.of(
                generator.generate(ScenarioType.LATENCY_SPIKE),
                generator.generate(ScenarioType.MEMORY_LEAK),
                generator.generate(ScenarioType.DB_POOL_EXHAUSTION)
        );

        System.out.println("Generated " + scenarios.size() + " incident scenarios.");

        // 4. Run evaluation
        System.out.println("Running evaluation...");
        EvaluationSummary summary = evaluator.evaluate(scenarios);

        // 5. Print formatted report
        String report = evaluator.formatReport(summary);
        System.out.println(report);
    }
}
