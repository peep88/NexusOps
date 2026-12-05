package com.nexusops.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentIntegrationTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void buffersDuringOutageAndFlushesInBoundedChunksWhenBackendRecovers() throws Exception {
        AtomicInteger metricRequests = new AtomicInteger();
        AtomicInteger responseCode = new AtomicInteger(503);
        List<Integer> receivedBatchSizes = Collections.synchronizedList(new ArrayList<>());

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/agent/config", exchange -> {
            byte[] body = "{\"data\":{\"collectionIntervalSeconds\":15},\"meta\":{\"requestId\":\"1\"},\"error\":null}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/api/v1/agent/metrics", exchange -> {
            metricRequests.incrementAndGet();
            String payload = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int status = responseCode.get();
            if (status >= 200 && status < 300) {
                JsonNode node = JSON.readTree(payload);
                receivedBatchSizes.add(node.path("samples").size());
            }
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        AgentConfig config = new AgentConfig(baseUrl, "agent-1", "nxs_secret", 30, 5000, 60, 5);
        NexusOpsClient client = new NexusOpsClient(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
                config,
                2,
                0L,
                millis -> {}
        );
        MetricBuffer buffer = new MetricBuffer(5000);
        AtomicInteger batchSeq = new AtomicInteger();
        MetricCollector collector = () -> {
            int seq = batchSeq.incrementAndGet();
            List<Map<String, Object>> list = new ArrayList<>(600);
            for (int i = 0; i < 600; i++) {
                list.add(Map.of(
                        "metricType", "cpu",
                        "metricName", "cpu.usage_percent",
                        "value", seq,
                        "unit", "percent",
                        "labels", Map.of(),
                        "recordedAt", Instant.now().toString()
                ));
            }
            return list;
        };

        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        try (AgentRunner runner = new AgentRunner(
                config, collector, client, buffer, scheduler,
                Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC)
        )) {
            runner.pollConfigIfDue(true);
            assertEquals(15, runner.currentIntervalSeconds());

            // Outage cycle 1: 600 samples stay buffered
            runner.runCycle();
            assertEquals(600, buffer.size());

            // Outage cycle 2: 1200 samples buffered
            runner.runCycle();
            assertEquals(1200, buffer.size());

            // Recovery cycle 3: collects 600 more (1800 total), flushes 1000 + 800
            responseCode.set(200);
            runner.runCycle();
            assertEquals(0, buffer.size());
            assertEquals(List.of(1000, 800), receivedBatchSizes);
        }
    }

    @Test
    void doesNotRetryOnUnauthorizedOrBadRequest() throws IOException {
        AtomicInteger calls = new AtomicInteger();
        AtomicInteger statusToReturn = new AtomicInteger(401);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/agent/metrics", exchange -> {
            calls.incrementAndGet();
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(statusToReturn.get(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        AgentConfig config = new AgentConfig(baseUrl, "agent-1", "bad-cred", 30, 1000, 60, 5);
        NexusOpsClient client = new NexusOpsClient(
                HttpClient.newHttpClient(), config, 3, 0L, millis -> {}
        );

        NexusOpsClient.NonRetryableAgentException unauthorized = assertThrows(
                NexusOpsClient.NonRetryableAgentException.class,
                () -> client.sendMetrics(List.of(Map.of("metricName", "cpu.usage_percent")))
        );
        assertEquals(401, unauthorized.statusCode());
        assertEquals(false, unauthorized.dropBatch());
        assertEquals(1, calls.get());

        statusToReturn.set(400);
        NexusOpsClient.NonRetryableAgentException badRequest = assertThrows(
                NexusOpsClient.NonRetryableAgentException.class,
                () -> client.sendMetrics(List.of(Map.of("metricName", "cpu.usage_percent")))
        );
        assertEquals(400, badRequest.statusCode());
        assertEquals(true, badRequest.dropBatch());
        assertEquals(2, calls.get());
    }
}
