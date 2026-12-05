package com.nexusops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nexusops.metrics.MetricRetentionJob;
import com.nexusops.server.ServerStalenessJob;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "nexusops.security.jwt-secret=test-jwt-secret-with-at-least-32-characters",
        "nexusops.scheduling.enabled=false",
        "nexusops.metrics.retention-days=30"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class TelemetryIntegrationTest {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ServerStalenessJob stalenessJob;

    @Autowired
    private MetricRetentionJob retentionJob;

    @Test
    void endToEndTelemetryConfigAggregationStalenessAndRetention() throws Exception {
        MvcResult authResult = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "admin@nexusops.local",
                                  "password": "correct-horse-battery-staple",
                                  "displayName": "Admin User"
                                }
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String accessToken = objectMapper.readTree(authResult.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        MvcResult serverResult = mockMvc.perform(post("/api/v1/servers")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "app-01",
                                  "hostname": "app-01.internal",
                                  "environment": "production",
                                  "description": "Primary app node",
                                  "collectionIntervalSeconds": 10
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.server.collectionIntervalSeconds").value(10))
                .andReturn();
        JsonNode serverData = objectMapper.readTree(serverResult.getResponse().getContentAsString()).path("data");
        String serverId = serverData.path("server").path("id").asText();
        String agentId = serverData.path("agentId").asText();
        String agentCredential = serverData.path("agentCredential").asText();

        // Agent config reflects persisted interval
        mockMvc.perform(get("/api/v1/agent/config")
                        .header("X-Agent-Id", agentId)
                        .header("X-Agent-Credential", agentCredential))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.collectionIntervalSeconds").value(10));

        // Update interval and verify agent sees the new value
        mockMvc.perform(patch("/api/v1/servers/" + serverId)
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "app-01",
                                  "hostname": "app-01.internal",
                                  "environment": "production",
                                  "description": "Primary app node",
                                  "collectionIntervalSeconds": 15
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.collectionIntervalSeconds").value(15));

        mockMvc.perform(get("/api/v1/agent/config")
                        .header("X-Agent-Id", agentId)
                        .header("X-Agent-Credential", agentCredential))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.collectionIntervalSeconds").value(15));

        // Ingest recent samples (same 5m bucket) + one stale sample older than 30 days
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant t1 = now.minusSeconds(30);
        Instant t2 = now.minusSeconds(10);
        Instant expired = now.minus(45, ChronoUnit.DAYS);

        String batchJson = """
                {
                  "samples": [
                    {"metricType":"cpu","metricName":"cpu.usage_percent","value":20.0,"unit":"percent","labels":{},"recordedAt":"%s"},
                    {"metricType":"cpu","metricName":"cpu.usage_percent","value":40.0,"unit":"percent","labels":{},"recordedAt":"%s"},
                    {"metricType":"memory","metricName":"memory.usage_percent","value":55.0,"unit":"percent","labels":{},"recordedAt":"%s"},
                    {"metricType":"cpu","metricName":"cpu.usage_percent","value":99.0,"unit":"percent","labels":{},"recordedAt":"%s"}
                  ]
                }
                """.formatted(t1, t2, t2, expired);

        mockMvc.perform(post("/api/v1/agent/metrics")
                        .header("X-Agent-Id", agentId)
                        .header("X-Agent-Credential", agentCredential)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchJson))
                .andExpect(status().isOk());

        // Server marked ONLINE
        mockMvc.perform(get("/api/v1/servers/" + serverId)
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ONLINE"));

        // Filtered raw query
        mockMvc.perform(get("/api/v1/servers/" + serverId + "/metrics")
                        .header("Authorization", "Bearer " + accessToken)
                        .param("metricName", "cpu.usage_percent")
                        .param("from", now.minusSeconds(120).toString())
                        .param("to", now.plusSeconds(10).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        // Aggregated date_bin query
        MvcResult aggResult = mockMvc.perform(get("/api/v1/servers/" + serverId + "/metrics/aggregated")
                        .header("Authorization", "Bearer " + accessToken)
                        .param("metricName", "cpu.usage_percent")
                        .param("from", now.minusSeconds(3600).toString())
                        .param("to", now.plusSeconds(60).toString())
                        .param("bucket", "5m"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode aggData = objectMapper.readTree(aggResult.getResponse().getContentAsString()).path("data");
        assertTrue(aggData.size() >= 1);
        double totalCount = 0;
        for (JsonNode point : aggData) {
            totalCount += point.path("sampleCount").asInt();
        }
        assertEquals(2, (int) totalCount);

        // Retention purges expired sample while preserving recent ones
        int purged = retentionJob.purgeExpiredSamples();
        assertEquals(1, purged);
        Integer remaining = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM metric_samples WHERE server_id = ?",
                Integer.class,
                UUID.fromString(serverId)
        );
        assertEquals(3, remaining);

        // Staleness job transitions ONLINE -> OFFLINE when last_seen_at is stale
        jdbcTemplate.update(
                "UPDATE servers SET last_seen_at = CURRENT_TIMESTAMP - INTERVAL '120 seconds' WHERE id = ?",
                UUID.fromString(serverId)
        );
        int markedOffline = stalenessJob.markStaleServers();
        assertEquals(1, markedOffline);
        mockMvc.perform(get("/api/v1/servers/" + serverId)
                        .header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("OFFLINE"));
    }
}
