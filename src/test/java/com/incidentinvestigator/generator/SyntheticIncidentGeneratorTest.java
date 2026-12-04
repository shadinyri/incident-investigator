package com.incidentinvestigator.generator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SyntheticIncidentGeneratorTest {

    @Test
    @DisplayName("Verify deterministic generation with same seed")
    void testDeterminism() {
        long seed = 12345L;
        SyntheticIncidentGenerator gen1 = new SyntheticIncidentGenerator(seed);
        SyntheticIncidentGenerator gen2 = new SyntheticIncidentGenerator(seed);

        IncidentScenario s1 = gen1.generate(ScenarioType.LATENCY_SPIKE);
        IncidentScenario s2 = gen2.generate(ScenarioType.LATENCY_SPIKE);

        assertEquals(s1.metrics().size(), s2.metrics().size());
        for (int i = 0; i < s1.metrics().size(); i++) {
            assertEquals(s1.metrics().get(i).value(), s2.metrics().get(i).value(), 0.0001);
        }
    }

    @Test
    @DisplayName("Verify LATENCY_SPIKE scenario contents")
    void testLatencySpikeScenario() {
        SyntheticIncidentGenerator gen = new SyntheticIncidentGenerator(42L);
        IncidentScenario scenario = gen.generate(ScenarioType.LATENCY_SPIKE);

        assertEquals(ScenarioType.LATENCY_SPIKE, scenario.type());
        assertFalse(scenario.metrics().isEmpty());
        assertFalse(scenario.logs().isEmpty());
        assertTrue(scenario.groundTruthCause().contains("Auth Service timeout"));
    }

    @Test
    @DisplayName("Verify MEMORY_LEAK scenario contents")
    void testMemoryLeakScenario() {
        SyntheticIncidentGenerator gen = new SyntheticIncidentGenerator(42L);
        IncidentScenario scenario = gen.generate(ScenarioType.MEMORY_LEAK);

        assertEquals(ScenarioType.MEMORY_LEAK, scenario.type());
        double firstValue = scenario.metrics().get(0).value();
        double lastValue = scenario.metrics().get(scenario.metrics().size() - 1).value();
        assertTrue(lastValue > firstValue, "Memory should increase in a leak scenario");
    }

    @Test
    @DisplayName("Verify DB_POOL_EXHAUSTION scenario contents")
    void testDbPoolScenario() {
        SyntheticIncidentGenerator gen = new SyntheticIncidentGenerator(42L);
        IncidentScenario scenario = gen.generate(ScenarioType.DB_POOL_EXHAUSTION);

        assertEquals(ScenarioType.DB_POOL_EXHAUSTION, scenario.type());
        long maxCount = scenario.metrics().stream().filter(m -> m.value() == 50.0).count();
        assertTrue(maxCount > 0, "Should hit max pool size of 50");
    }

    @Test
    @DisplayName("Verify HEALTHY scenario contents")
    void testHealthyScenario() {
        SyntheticIncidentGenerator gen = new SyntheticIncidentGenerator(42L);
        IncidentScenario scenario = gen.generate(ScenarioType.HEALTHY);

        assertEquals(ScenarioType.HEALTHY, scenario.type());
        assertFalse(scenario.metrics().isEmpty());
        assertTrue(scenario.logs().stream().allMatch(l -> "INFO".equalsIgnoreCase(l.level())));
        assertTrue(scenario.groundTruthCause().contains("No incident"));
    }
}
