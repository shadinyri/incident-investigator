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

    /**
     * Functional interface for sleeping between retries, enabling testable delay assertions.
     */
    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final HttpClient httpClient;
    private final String apiKey;
    private final String modelName;
    private final String endpointUrl;
    private final ObjectMapper objectMapper;
    private final Sleeper sleeper;
    private final long baseDelayMs;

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
        this(modelName, apiKey, httpClient, endpointUrl, Thread::sleep, 1000L);
    }

    /**
     * Package-private constructor for dependency injection and testing with custom sleeper and base delay.
     */
    GeminiClient(String modelName, String apiKey, HttpClient httpClient, String endpointUrl, Sleeper sleeper, long baseDelayMs) {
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
        this.sleeper = sleeper != null ? sleeper : Thread::sleep;
        this.baseDelayMs = baseDelayMs > 0 ? baseDelayMs : 1000L;
    }

    @Override
    public String generate(String prompt) {
        if (prompt == null) {
            throw new IllegalArgumentException("Prompt cannot be null");
        }
        LlmResponse response = generate(List.of(new LlmMessage("user", prompt)), List.of());
        return response.text() != null ? response.text() : "";
    }

    @Override
    public LlmResponse generate(List<LlmMessage> messages, List<ToolDefinition> tools) {
        if (messages == null || messages.isEmpty()) {
            throw new IllegalArgumentException("Messages cannot be null or empty");
        }

        try {
            List<Map<String, Object>> contentsList = new java.util.ArrayList<>();
            for (LlmMessage m : messages) {
                String role = m.role();
                String geminiRole = "user";
                if ("assistant".equalsIgnoreCase(role) || "model".equalsIgnoreCase(role)) {
                    geminiRole = "model";
                } else if ("tool".equalsIgnoreCase(role) || "function".equalsIgnoreCase(role)) {
                    geminiRole = "user";
                }

                List<Map<String, Object>> partsList = new java.util.ArrayList<>();

                if (m.content() != null && !m.content().isEmpty()) {
                    partsList.add(Map.of("text", m.content()));
                }

                if (m.toolCalls() != null && !m.toolCalls().isEmpty()) {
                    for (ToolCall tc : m.toolCalls()) {
                        Map<String, Object> args = tc.arguments() != null ? tc.arguments() : Map.of();
                        Map<String, Object> partMap = new java.util.HashMap<>();
                        partMap.put("functionCall", Map.of("name", tc.name(), "args", args));
                        if (tc.thoughtSignature() != null && !tc.thoughtSignature().isEmpty()) {
                            partMap.put("thoughtSignature", tc.thoughtSignature());
                        }
                        partsList.add(partMap);
                    }
                }

                if (m.toolResults() != null && !m.toolResults().isEmpty()) {
                    for (ToolResult tr : m.toolResults()) {
                        Map<String, Object> responseMap = Map.of("result", tr.content() != null ? tr.content() : "");
                        partsList.add(Map.of("functionResponse", Map.of("name", tr.name(), "response", responseMap)));
                    }
                }

                if (partsList.isEmpty()) {
                    partsList.add(Map.of("text", ""));
                }

                contentsList.add(Map.of("role", geminiRole, "parts", partsList));
            }

            Map<String, Object> requestBodyMap = new java.util.HashMap<>();
            requestBodyMap.put("contents", contentsList);

            if (tools != null && !tools.isEmpty()) {
                List<Map<String, Object>> functionDeclarations = new java.util.ArrayList<>();
                for (ToolDefinition td : tools) {
                    Map<String, Object> fd = new java.util.HashMap<>();
                    fd.put("name", td.name());
                    if (td.description() != null) {
                        fd.put("description", td.description());
                    }
                    if (td.parameters() != null) {
                        fd.put("parameters", td.parameters());
                    }
                    functionDeclarations.add(fd);
                }
                requestBodyMap.put("tools", List.of(Map.of("functionDeclarations", functionDeclarations)));
            }

            String jsonBody = objectMapper.writeValueAsString(requestBodyMap);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpointUrl))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            return sendWithRetry(request);

        } catch (LlmClientException e) {
            throw e;
        } catch (Exception e) {
            throw new LlmClientException("Failed to generate content from Gemini API", e);
        }
    }

    private LlmResponse sendWithRetry(HttpRequest request) {
        int maxRetries = 3;

        for (int attempt = 0; ; attempt++) {
            try {
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

                int statusCode = response.statusCode();
                String responseBody = response.body();

                if (statusCode >= 200 && statusCode < 300) {
                    return parseLlmResponse(responseBody);
                }

                boolean isRateLimit = (statusCode == 429);
                boolean isServerError = (statusCode >= 500 && statusCode <= 599);

                if ((isRateLimit || isServerError) && attempt < maxRetries) {
                    long delay = baseDelayMs * (1L << attempt);
                    sleeper.sleep(delay);
                    continue;
                }

                throw new LlmClientException("Gemini API request failed with HTTP status " + statusCode + ": " + responseBody);

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new LlmClientException("Gemini API request was interrupted", e);
            } catch (IOException e) {
                if (attempt < maxRetries) {
                    try {
                        long delay = baseDelayMs * (1L << attempt);
                        sleeper.sleep(delay);
                        continue;
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new LlmClientException("Gemini API request was interrupted", ie);
                    }
                }
                throw new LlmClientException("Gemini API network or I/O error occurred", e);
            } catch (LlmClientException e) {
                throw e;
            } catch (Exception e) {
                throw new LlmClientException("Failed to generate content from Gemini API", e);
            }
        }
    }

    private LlmResponse parseLlmResponse(String responseBody) {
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

            StringBuilder textBuilder = new StringBuilder();
            List<ToolCall> toolCalls = new java.util.ArrayList<>();
            int toolCallIndex = 0;

            for (JsonNode part : parts) {
                if (part.has("text")) {
                    textBuilder.append(part.get("text").asText());
                }
                if (part.has("functionCall")) {
                    JsonNode fc = part.get("functionCall");
                    String name = fc.has("name") ? fc.get("name").asText() : "unknownTool";
                    Map<String, Object> args = Map.of();
                    if (fc.has("args") && fc.get("args").isObject()) {
                        args = objectMapper.convertValue(fc.get("args"), Map.class);
                    }
                    String id = name + "-" + (++toolCallIndex);
                    String thoughtSignature = null;
                    if (part.has("thoughtSignature") && !part.get("thoughtSignature").isNull()) {
                        thoughtSignature = part.get("thoughtSignature").asText();
                    } else if (part.has("thought_signature") && !part.get("thought_signature").isNull()) {
                        thoughtSignature = part.get("thought_signature").asText();
                    }
                    toolCalls.add(new ToolCall(id, name, args, thoughtSignature));
                }
            }

            String text = textBuilder.length() > 0 ? textBuilder.toString() : null;
            return new LlmResponse(text, toolCalls);
        } catch (LlmClientException e) {
            throw e;
        } catch (Exception e) {
            throw new LlmClientException("Failed to parse Gemini API response JSON: " + responseBody, e);
        }
    }
}
