package com.incidentinvestigator.eval;

import com.incidentinvestigator.agent.InvestigationReport;
import com.incidentinvestigator.detector.Anomaly;
import com.incidentinvestigator.detector.RollingZScoreDetector;
import com.incidentinvestigator.generator.IncidentScenario;
import com.incidentinvestigator.generator.ScenarioType;
import com.incidentinvestigator.generator.SyntheticIncidentGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RegexBaselineInvestigatorTest {

    @Test
    @DisplayName("Regex baseline correctly identifies healthy scenario")
    void testHealthyScenarioInvestigation() {
        SyntheticIncidentGenerator generator = new SyntheticIncidentGenerator(42L);
        IncidentScenario scenario = generator.generate(ScenarioType.HEALTHY);
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.5);

        List<Anomaly> anomalies = detector.detect(scenario.metrics());
        RegexBaselineInvestigator baseline = new RegexBaselineInvestigator();
        InvestigationReport report = baseline.investigate(scenario, anomalies);

        assertNotNull(report);
        assertTrue(report.rootCause().toLowerCase().contains("no incident"));
        assertEquals(0.95, report.confidence());
        assertTrue(report.recommendedAction().toLowerCase().contains("monitoring"));
    }

    @Test
    @DisplayName("Regex baseline identifies latency spike scenario")
    void testLatencySpikeInvestigation() {
        SyntheticIncidentGenerator generator = new SyntheticIncidentGenerator(42L);
        IncidentScenario scenario = generator.generate(ScenarioType.LATENCY_SPIKE);
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.5);

        List<Anomaly> anomalies = detector.detect(scenario.metrics());
        RegexBaselineInvestigator baseline = new RegexBaselineInvestigator();
        InvestigationReport report = baseline.investigate(scenario, anomalies);

        assertNotNull(report);
        assertTrue(report.rootCause().toLowerCase().contains("timeout") || report.rootCause().toLowerCase().contains("latency") || report.rootCause().toLowerCase().contains("anomaly"));
        assertFalse(report.evidence().isEmpty());
    }

    @Test
    @DisplayName("Regex baseline identifies memory leak scenario")
    void testMemoryLeakInvestigation() {
        SyntheticIncidentGenerator generator = new SyntheticIncidentGenerator(42L);
        IncidentScenario scenario = generator.generate(ScenarioType.MEMORY_LEAK);
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.5);

        List<Anomaly> anomalies = detector.detect(scenario.metrics());
        RegexBaselineInvestigator baseline = new RegexBaselineInvestigator();
        InvestigationReport report = baseline.investigate(scenario, anomalies);

        assertNotNull(report);
        assertTrue(report.rootCause().toLowerCase().contains("memory") || report.rootCause().toLowerCase().contains("leak") || report.rootCause().toLowerCase().contains("anomaly"));
    }

    @Test
    @DisplayName("Regex baseline identifies DB pool exhaustion scenario")
    void testDbPoolExhaustionInvestigation() {
        SyntheticIncidentGenerator generator = new SyntheticIncidentGenerator(42L);
        IncidentScenario scenario = generator.generate(ScenarioType.DB_POOL_EXHAUSTION);
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 2.5);

        List<Anomaly> anomalies = detector.detect(scenario.metrics());
        RegexBaselineInvestigator baseline = new RegexBaselineInvestigator();
        InvestigationReport report = baseline.investigate(scenario, anomalies);

        assertNotNull(report);
        assertTrue(report.rootCause().toLowerCase().contains("connection") || report.rootCause().toLowerCase().contains("pool") || report.rootCause().toLowerCase().contains("anomaly"));
    }
}
