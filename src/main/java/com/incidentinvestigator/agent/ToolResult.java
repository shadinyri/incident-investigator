package com.incidentinvestigator.agent;

/**
 * Represents the result of executing a tool call.
 */
public record ToolResult(
        String toolCallId,
        String name,
        String content
) {
}
