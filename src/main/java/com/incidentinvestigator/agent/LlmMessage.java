package com.incidentinvestigator.agent;

import java.util.List;

/**
 * Represents a message in the LLM conversation history.
 */
public record LlmMessage(
        String role, // "user", "assistant", "tool"
        String content,
        List<ToolCall> toolCalls,
        List<ToolResult> toolResults
) {
    public LlmMessage(String role, String content) {
        this(role, content, List.of(), List.of());
    }

    public LlmMessage(String role, String content, List<ToolCall> toolCalls) {
        this(role, content, toolCalls != null ? toolCalls : List.of(), List.of());
    }

    public LlmMessage(String role, List<ToolResult> toolResults) {
        this(role, null, List.of(), toolResults != null ? toolResults : List.of());
    }
}
