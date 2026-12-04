package com.incidentinvestigator.agent;

import java.util.Map;

/**
 * Definition of a tool available to the LLM.
 */
public record ToolDefinition(
        String name,
        String description,
        Map<String, Object> parameters
) {
}
