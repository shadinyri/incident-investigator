package com.incidentinvestigator.agent;

import java.util.Map;

/**
 * Represents a tool call requested by the LLM.
 */
public record ToolCall(
        String id,
        String name,
        Map<String, Object> arguments
) {
}
