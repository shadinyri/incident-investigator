package com.incidentinvestigator.generator;

import java.time.Instant;

/**
 * Represents a deployment event in the system.
 */
public record DeploymentEvent(
        Instant timestamp,
        String service,
        String version,
        String description
) {
}
