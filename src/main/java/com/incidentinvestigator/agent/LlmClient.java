package com.incidentinvestigator.agent;

import java.util.List;

/**
 * Interface for Large Language Model clients.
 */
public interface LlmClient {

    /**
     * Generates a text response for the given prompt.
     *
     * @param prompt the input prompt
     * @return the generated text response
     * @throws LlmClientException if generation fails
     */
    String generate(String prompt);

    /**
     * Generates a response supporting multi-turn conversation history and tool definitions.
     *
     * @param messages the conversation history
     * @param tools    the available tool definitions
     * @return LlmResponse containing text and/or tool calls
     * @throws LlmClientException if generation fails
     */
    default LlmResponse generate(List<LlmMessage> messages, List<ToolDefinition> tools) {
        StringBuilder sb = new StringBuilder();
        for (LlmMessage m : messages) {
            if (m.role() != null && m.content() != null) {
                sb.append(m.role()).append(": ").append(m.content()).append("\n");
            }
        }
        String text = generate(sb.toString());
        return new LlmResponse(text, List.of());
    }
}
