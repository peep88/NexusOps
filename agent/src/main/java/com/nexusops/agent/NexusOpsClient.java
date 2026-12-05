package com.nexusops.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.ThreadLocalRandom;

public class NexusOpsClient {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient httpClient;
    private final AgentConfig config;
    private final int maxAttempts;
    private final long baseBackoffMs;
    private final Sleeper sleeper;

    public NexusOpsClient(AgentConfig config) {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(config.requestTimeoutSeconds()))
                        .build(),
                config,
                3,
                500L,
                Thread::sleep
        );
    }

    NexusOpsClient(
            HttpClient httpClient,
            AgentConfig config,
            int maxAttempts,
            long baseBackoffMs,
            Sleeper sleeper
    ) {
        this.httpClient = httpClient;
        this.config = config;
        this.maxAttempts = maxAttempts;
        this.baseBackoffMs = baseBackoffMs;
        this.sleeper = sleeper;
    }

    public OptionalInt fetchConfig() {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(config.serverUrl() + "/api/v1/agent/config"))
                    .timeout(Duration.ofSeconds(config.requestTimeoutSeconds()))
                    .header("X-Agent-Id", config.agentId())
                    .header("X-Agent-Credential", config.credential())
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                JsonNode root = JSON.readTree(response.body());
                JsonNode intervalNode = root.path("data").path("collectionIntervalSeconds");
                if (intervalNode.isInt()) {
                    return OptionalInt.of(intervalNode.asInt());
                }
            } else {
                System.err.println("Config poll returned HTTP " + response.statusCode());
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (Exception exception) {
            System.err.println("Config poll failed: " + exception.getMessage());
        }
        return OptionalInt.empty();
    }

    public void sendHeartbeat() throws AgentDeliveryException {
        postWithRetry("/api/v1/agent/heartbeat", "{}");
    }

    public void sendMetrics(List<Map<String, Object>> samples) throws AgentDeliveryException {
        String body;
        try {
            body = JSON.writeValueAsString(Map.of("samples", samples));
        } catch (IOException exception) {
            throw new NonRetryableAgentException(400, "Failed to serialize metric batch", true);
        }
        postWithRetry("/api/v1/agent/metrics", body);
    }

    private void postWithRetry(String path, String body) throws AgentDeliveryException {
        AgentDeliveryException lastTransient = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(config.serverUrl() + path))
                        .timeout(Duration.ofSeconds(config.requestTimeoutSeconds()))
                        .header("Content-Type", "application/json")
                        .header("X-Agent-Id", config.agentId())
                        .header("X-Agent-Credential", config.credential())
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return;
                }
                if (isNonRetryableClientError(status)) {
                    boolean dropBatch = status != 401 && status != 403;
                    throw new NonRetryableAgentException(
                            status,
                            "NexusOps returned HTTP " + status + ": " + response.body(),
                            dropBatch
                    );
                }
                lastTransient = new TransientAgentException(
                        "NexusOps returned HTTP " + status + ": " + response.body()
                );
            } catch (NonRetryableAgentException exception) {
                throw exception;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new TransientAgentException("Agent request interrupted", exception);
            } catch (Exception exception) {
                lastTransient = new TransientAgentException(exception.getMessage(), exception);
            }

            if (attempt < maxAttempts) {
                sleepWithBackoff(attempt);
            }
        }
        throw lastTransient == null ? new TransientAgentException("Agent request failed") : lastTransient;
    }

    private static boolean isNonRetryableClientError(int status) {
        return status >= 400 && status < 500 && status != 408 && status != 429;
    }

    private void sleepWithBackoff(int attempt) throws TransientAgentException {
        long exponential = baseBackoffMs * (1L << (attempt - 1));
        long jitter = baseBackoffMs > 0 ? ThreadLocalRandom.current().nextLong(0, Math.max(1L, exponential / 2)) : 0L;
        try {
            sleeper.sleep(exponential + jitter);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new TransientAgentException("Backoff sleep interrupted", exception);
        }
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public abstract static class AgentDeliveryException extends Exception {
        protected AgentDeliveryException(String message) {
            super(message);
        }

        protected AgentDeliveryException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static final class TransientAgentException extends AgentDeliveryException {
        public TransientAgentException(String message) {
            super(message);
        }

        public TransientAgentException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static final class NonRetryableAgentException extends AgentDeliveryException {
        private final int statusCode;
        private final boolean dropBatch;

        public NonRetryableAgentException(int statusCode, String message, boolean dropBatch) {
            super(message);
            this.statusCode = statusCode;
            this.dropBatch = dropBatch;
        }

        public int statusCode() {
            return statusCode;
        }

        public boolean dropBatch() {
            return dropBatch;
        }
    }
}
