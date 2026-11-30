package com.incidentinvestigator.agent;

/**
 * Custom runtime exception thrown when an LLM client operation fails.
 */
public class LlmClientException extends RuntimeException {

    public LlmClientException(String message) {
        super(message);
    }

    public LlmClientException(String message, Throwable cause) {
        super(message, cause);
    }
}
