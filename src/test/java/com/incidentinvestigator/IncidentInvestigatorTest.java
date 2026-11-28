package com.incidentinvestigator;

import com.incidentinvestigator.agent.InvestigatorAgent;
import com.incidentinvestigator.detector.IncidentDetector;
import com.incidentinvestigator.eval.IncidentEvaluator;
import com.incidentinvestigator.generator.IncidentGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class IncidentInvestigatorTest {

    @Test
    @DisplayName("Verify package structure and classes are present")
    void testPackageSkeleton() {
        assertNotNull(IncidentGenerator.class);
        assertNotNull(IncidentDetector.class);
        assertNotNull(InvestigatorAgent.class);
        assertNotNull(IncidentEvaluator.class);
    }
}
