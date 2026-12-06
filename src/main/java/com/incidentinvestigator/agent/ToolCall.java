package com.incidentinvestigator.agent;

import java.util.Map;

public record ToolCall(
        String id,
        String name,
        Map<String, Object> arguments,
        String thoughtSignature
) {
    public ToolCall(String id, String name, Map<String, Object> arguments) {
        this(id, name, arguments, null);
    }
}
