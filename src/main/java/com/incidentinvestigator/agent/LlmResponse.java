package com.incidentinvestigator.agent;

import java.util.List;

/**
 * Response from the LLM containing text and/or requested tool calls.
 */
public record LlmResponse(
        String text,
        List<ToolCall> toolCalls
) {
    public LlmResponse(String text) {
        this(text, List.of());
    }
}
