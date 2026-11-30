package com.incidentinvestigator.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Gemini REST API client implementing LlmClient using Java 21 HttpClient and Jackson.
 */
public class GeminiClient implements LlmClient {

    private static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";
    private static final String DEFAULT_ENDPOINT_TEMPLATE = "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent";

    private final HttpClient httpClient;
    private final String apiKey;
    private final String modelName;
    private final String endpointUrl;
    private final ObjectMapper objectMapper;

    private static String resolveDefaultModel() {
        String envModel = System.getenv("GEMINI_MODEL");
        if (envModel != null && !envModel.trim().isEmpty()) {
            return envModel.trim();
        }
        return DEFAULT_MODEL;
    }

    /**
     * Constructs a GeminiClient reading credentials from GEMINI_API_KEY environment variable.
     */
    public GeminiClient() {
        this(resolveDefaultModel());
    }

    /**
     * Constructs a GeminiClient with a custom model name, reading API key from GEMINI_API_KEY.
     *
     * @param modelName the Gemini model name
     */
    public GeminiClient(String modelName) {
        this(
                (modelName == null || modelName.trim().isEmpty()) ? resolveDefaultModel() : modelName,
                System.getenv("GEMINI_API_KEY"),
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(10))
                        .build(),
                String.format(DEFAULT_ENDPOINT_TEMPLATE, (modelName == null || modelName.trim().isEmpty()) ? resolveDefaultModel() : modelName)
        );
    }

    /**
     * Package-private constructor for dependency injection and testing.
     */
    GeminiClient(String modelName, String apiKey, HttpClient httpClient, String endpointUrl) {
        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new LlmClientException("Gemini API key is missing or blank. Please set the GEMINI_API_KEY environment variable.");
        }
        if (modelName == null || modelName.trim().isEmpty()) {
            throw new LlmClientException("Model name cannot be null or blank.");
        }
        this.modelName = modelName;
        this.apiKey = apiKey;
        this.httpClient = httpClient != null ? httpClient : HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.endpointUrl = endpointUrl != null ? endpointUrl : String.format(DEFAULT_ENDPOINT_TEMPLATE, modelName);
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public String generate(String prompt) {
        if (prompt == null) {
            throw new IllegalArgumentException("Prompt cannot be null");
        }

        try {
            // Build Gemini REST API request body
            Map<String, Object> requestBodyMap = Map.of(
                    "contents", List.of(
                            Map.of("parts", List.of(
                                    Map.of("text", prompt)
                            ))
                    )
            );
            String jsonBody = objectMapper.writeValueAsString(requestBodyMap);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpointUrl))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            int statusCode = response.statusCode();
            String responseBody = response.body();

            if (statusCode < 200 || statusCode >= 300) {
                throw new LlmClientException("Gemini API request failed with HTTP status " + statusCode + ": " + responseBody);
            }

            return parseResponseText(responseBody);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmClientException("Gemini API request was interrupted", e);
        } catch (IOException e) {
            throw new LlmClientException("Gemini API network or I/O error occurred", e);
        } catch (Exception e) {
            if (e instanceof LlmClientException) {
                throw (LlmClientException) e;
            }
            throw new LlmClientException("Failed to generate content from Gemini API", e);
        }
    }

    private String parseResponseText(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode candidates = root.get("candidates");
            if (candidates == null || !candidates.isArray() || candidates.isEmpty()) {
                throw new LlmClientException("Invalid Gemini API response: missing or empty 'candidates' array. Response: " + responseBody);
            }

            JsonNode firstCandidate = candidates.get(0);
            JsonNode content = firstCandidate.get("content");
            if (content == null) {
                throw new LlmClientException("Invalid Gemini API response: missing 'content' in candidate. Response: " + responseBody);
            }

            JsonNode parts = content.get("parts");
            if (parts == null || !parts.isArray() || parts.isEmpty()) {
                throw new LlmClientException("Invalid Gemini API response: missing or empty 'parts' array in content. Response: " + responseBody);
            }

            JsonNode firstPart = parts.get(0);
            JsonNode textNode = firstPart.get("text");
            if (textNode == null || !textNode.isTextual()) {
                throw new LlmClientException("Invalid Gemini API response: missing or non-textual 'text' field in part. Response: " + responseBody);
            }

            return textNode.asText();
        } catch (LlmClientException e) {
            throw e;
        } catch (Exception e) {
            throw new LlmClientException("Failed to parse Gemini API response JSON: " + responseBody, e);
        }
    }
}
