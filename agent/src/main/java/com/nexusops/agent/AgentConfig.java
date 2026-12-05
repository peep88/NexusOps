package com.nexusops.agent;

import java.util.Map;

public record AgentConfig(
        String serverUrl,
        String agentId,
        String credential,
        int collectionIntervalSeconds,
        int maxBufferSamples,
        int configPollSeconds,
        int requestTimeoutSeconds
) {
    public static final int DEFAULT_INTERVAL_SECONDS = 30;
    public static final int MIN_INTERVAL_SECONDS = 5;
    public static final int MAX_INTERVAL_SECONDS = 3600;
    public static final int DEFAULT_MAX_BUFFER_SAMPLES = 10_000;
    public static final int DEFAULT_CONFIG_POLL_SECONDS = 60;
    public static final int DEFAULT_REQUEST_TIMEOUT_SECONDS = 10;

    public AgentConfig {
        if (serverUrl == null || serverUrl.isBlank()) {
            throw new IllegalArgumentException("NEXUSOPS_SERVER_URL is required");
        }
        serverUrl = serverUrl.trim().replaceAll("/+$", "");
        if (agentId == null || agentId.isBlank()) {
            throw new IllegalArgumentException("NEXUSOPS_AGENT_ID is required");
        }
        if (credential == null || credential.isBlank()) {
            throw new IllegalArgumentException("NEXUSOPS_AGENT_CREDENTIAL is required");
        }
        if (collectionIntervalSeconds < MIN_INTERVAL_SECONDS || collectionIntervalSeconds > MAX_INTERVAL_SECONDS) {
            throw new IllegalArgumentException(
                    "NEXUSOPS_COLLECTION_INTERVAL_SECONDS must be between "
                            + MIN_INTERVAL_SECONDS + " and " + MAX_INTERVAL_SECONDS
            );
        }
        if (maxBufferSamples < 100) {
            throw new IllegalArgumentException("NEXUSOPS_AGENT_MAX_BUFFER_SAMPLES must be at least 100");
        }
        if (configPollSeconds < 5) {
            throw new IllegalArgumentException("NEXUSOPS_CONFIG_POLL_INTERVAL_SECONDS must be at least 5");
        }
        if (requestTimeoutSeconds < 1) {
            throw new IllegalArgumentException("Request timeout must be at least 1 second");
        }
    }

    public static AgentConfig fromEnv() {
        return fromMap(System.getenv());
    }

    static AgentConfig fromMap(Map<String, String> env) {
        String serverUrl = env.get("NEXUSOPS_SERVER_URL");
        String agentId = env.get("NEXUSOPS_AGENT_ID");
        String credential = env.get("NEXUSOPS_AGENT_CREDENTIAL");
        int interval = parseInt(env, "NEXUSOPS_COLLECTION_INTERVAL_SECONDS", DEFAULT_INTERVAL_SECONDS);
        int maxBuffer = parseInt(env, "NEXUSOPS_AGENT_MAX_BUFFER_SAMPLES", DEFAULT_MAX_BUFFER_SAMPLES);
        int configPoll = parseInt(env, "NEXUSOPS_CONFIG_POLL_INTERVAL_SECONDS", DEFAULT_CONFIG_POLL_SECONDS);
        int timeout = parseInt(env, "NEXUSOPS_AGENT_REQUEST_TIMEOUT_SECONDS", DEFAULT_REQUEST_TIMEOUT_SECONDS);
        return new AgentConfig(serverUrl, agentId, credential, interval, maxBuffer, configPoll, timeout);
    }

    private static int parseInt(Map<String, String> env, String key, int defaultValue) {
        String raw = env.get(key);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        return Integer.parseInt(raw.trim());
    }
}
