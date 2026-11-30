package com.incidentinvestigator.agent;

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
}
