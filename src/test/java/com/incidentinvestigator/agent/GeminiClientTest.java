package com.incidentinvestigator.agent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;

class GeminiClientTest {

    @Test
    @DisplayName("Fail fast when API key is missing or blank")
    void testMissingApiKey() {
        assertThrows(LlmClientException.class, () -> new GeminiClient("gemini-2.5-flash", null, null, "http://localhost"));
        assertThrows(LlmClientException.class, () -> new GeminiClient("gemini-2.5-flash", "   ", null, "http://localhost"));
    }

    @Test
    @DisplayName("Successfully serialize request, send with x-goog-api-key header, and parse response text")
    void testSuccessfulGeneration() throws Exception {
        String responseJson = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          {
                            "text": "Analysis complete: No incident detected."
                          }
                        ]
                      }
                    }
                  ]
                }
                """;

        StubHttpClient stubClient = new StubHttpClient(200, responseJson, null);
        GeminiClient client = new GeminiClient("gemini-2.5-flash", "test-api-key", stubClient, "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent");

        String result = client.generate("Analyze this log");

        assertEquals("Analysis complete: No incident detected.", result);
        assertNotNull(stubClient.capturedRequest);
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent", stubClient.capturedRequest.uri().toString());
        assertEquals("test-api-key", stubClient.capturedRequest.headers().firstValue("x-goog-api-key").orElse(null));
        assertEquals("application/json", stubClient.capturedRequest.headers().firstValue("Content-Type").orElse(null));
    }

    @Test
    @DisplayName("Throw LlmClientException on HTTP 429 Too Many Requests")
    void testHttpError429() {
        StubHttpClient stubClient = new StubHttpClient(429, "Rate limit exceeded", null);
        GeminiClient client = new GeminiClient("gemini-2.5-flash", "test-api-key", stubClient, "https://localhost/api");

        LlmClientException ex = assertThrows(LlmClientException.class, () -> client.generate("test"));
        assertTrue(ex.getMessage().contains("429"));
    }

    @Test
    @DisplayName("Throw LlmClientException on HTTP 500 Internal Server Error")
    void testHttpError500() {
        StubHttpClient stubClient = new StubHttpClient(500, "Internal Server Error", null);
        GeminiClient client = new GeminiClient("gemini-2.5-flash", "test-api-key", stubClient, "https://localhost/api");

        LlmClientException ex = assertThrows(LlmClientException.class, () -> client.generate("test"));
        assertTrue(ex.getMessage().contains("500"));
    }

    @Test
    @DisplayName("Throw LlmClientException on malformed JSON response")
    void testMalformedJsonResponse() {
        StubHttpClient stubClient = new StubHttpClient(200, "not-valid-json", null);
        GeminiClient client = new GeminiClient("gemini-2.5-flash", "test-api-key", stubClient, "https://localhost/api");

        assertThrows(LlmClientException.class, () -> client.generate("test"));
    }

    @Test
    @DisplayName("Throw LlmClientException when candidates array is missing")
    void testMissingCandidatesResponse() {
        StubHttpClient stubClient = new StubHttpClient(200, "{\"error\": \"something\"}", null);
        GeminiClient client = new GeminiClient("gemini-2.5-flash", "test-api-key", stubClient, "https://localhost/api");

        assertThrows(LlmClientException.class, () -> client.generate("test"));
    }

    @Test
    @DisplayName("Throw LlmClientException on IOException network failure")
    void testIoExceptionHandling() {
        StubHttpClient stubClient = new StubHttpClient(new IOException("Network down"));
        GeminiClient client = new GeminiClient("gemini-2.5-flash", "test-api-key", stubClient, "https://localhost/api");

        assertThrows(LlmClientException.class, () -> client.generate("test"));
    }

    @Test
    @DisplayName("Throw LlmClientException and restore interrupt status on InterruptedException")
    void testInterruptedExceptionHandling() {
        StubHttpClient stubClient = new StubHttpClient(new InterruptedException("Interrupted"));
        GeminiClient client = new GeminiClient("gemini-2.5-flash", "test-api-key", stubClient, "https://localhost/api");

        assertThrows(LlmClientException.class, () -> client.generate("test"));
        assertTrue(Thread.currentThread().isInterrupted(), "Thread interrupt status should be restored");
        // Clear interrupt status for subsequent tests
        Thread.interrupted();
    }

    // Stub HttpClient for unit testing
    private static class StubHttpClient extends HttpClient {
        private final int statusCode;
        private final String responseBody;
        private final IOException ioException;
        private final InterruptedException interruptedException;
        private HttpRequest capturedRequest;

        StubHttpClient(int statusCode, String responseBody, IOException ioException) {
            this.statusCode = statusCode;
            this.responseBody = responseBody;
            this.ioException = ioException;
            this.interruptedException = null;
        }

        StubHttpClient(IOException ioException) {
            this.statusCode = 0;
            this.responseBody = null;
            this.ioException = ioException;
            this.interruptedException = null;
        }

        StubHttpClient(InterruptedException interruptedException) {
            this.statusCode = 0;
            this.responseBody = null;
            this.ioException = null;
            this.interruptedException = interruptedException;
        }

        @Override
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) throws IOException, InterruptedException {
            this.capturedRequest = request;
            if (ioException != null) {
                throw ioException;
            }
            if (interruptedException != null) {
                throw interruptedException;
            }
            return new StubHttpResponse<>(statusCode, responseBody, request);
        }

        @Override
        public Optional<CookieHandler> cookieHandler() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> connectTimeout() {
            return Optional.empty();
        }

        @Override
        public Redirect followRedirects() {
            return Redirect.NORMAL;
        }

        @Override
        public Optional<ProxySelector> proxy() {
            return Optional.empty();
        }

        @Override
        public SSLContext sslContext() {
            return null;
        }

        @Override
        public SSLParameters sslParameters() {
            return null;
        }

        @Override
        public Optional<Authenticator> authenticator() {
            return Optional.empty();
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_2;
        }

        @Override
        public Optional<Executor> executor() {
            return Optional.empty();
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler) {
            return null;
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> responseBodyHandler, HttpResponse.PushPromiseHandler<T> pushPromiseHandler) {
            return null;
        }
    }

    private static class StubHttpResponse<T> implements HttpResponse<T> {
        private final int statusCode;
        private final String body;
        private final HttpRequest request;

        StubHttpResponse(int statusCode, String body, HttpRequest request) {
            this.statusCode = statusCode;
            this.body = body;
            this.request = request;
        }

        @Override
        public int statusCode() {
            return statusCode;
        }

        @Override
        public HttpRequest request() {
            return request;
        }

        @Override
        public Optional<HttpResponse<T>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public HttpHeaders headers() {
            return HttpHeaders.of(Map.of(), (k, v) -> true);
        }

        @Override
        @SuppressWarnings("unchecked")
        public T body() {
            return (T) body;
        }

        @Override
        public Optional<SSLSession> sslSession() {
            return Optional.empty();
        }

        @Override
        public URI uri() {
            return request.uri();
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_2;
        }
    }
}
