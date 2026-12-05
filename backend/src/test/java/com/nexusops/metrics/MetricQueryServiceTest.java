package com.nexusops.metrics;

import com.nexusops.server.ServerService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class MetricQueryServiceTest {
    private final ServerService serverService = mock(ServerService.class);
    private final MetricRepository metricRepository = mock(MetricRepository.class);
    private final MetricQueryService service = new MetricQueryService(serverService, metricRepository);

    @Test
    void rejectsLimitsOutsideTheSupportedRange() {
        UUID serverId = UUID.randomUUID();

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.findLatest(serverId, 1001)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(serverService, metricRepository);
    }

    @Test
    void checksServerExistsBeforeQueryingSamples() {
        UUID serverId = UUID.randomUUID();

        service.findLatest(serverId, 300);

        verify(serverService).get(serverId);
        verify(metricRepository).findLatestForServer(serverId, 300);
    }

    @Test
    void rejectsReversedTimeRangeOnFilteredQuery() {
        UUID serverId = UUID.randomUUID();
        Instant from = Instant.parse("2026-12-05T12:00:00Z");
        Instant to = Instant.parse("2026-12-05T11:00:00Z");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.findMetrics(serverId, "cpu.usage_percent", from, to, 100)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(serverService, metricRepository);
    }

    @Test
    void rejectsUnsupportedAggregationBucket() {
        UUID serverId = UUID.randomUUID();

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.aggregateMetrics(
                        serverId,
                        null,
                        Instant.parse("2026-12-05T10:00:00Z"),
                        Instant.parse("2026-12-05T11:00:00Z"),
                        "2m"
                )
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(serverService, metricRepository);
    }

    @Test
    void delegatesAggregatedMetricsWithMappedInterval() {
        UUID serverId = UUID.randomUUID();
        Instant from = Instant.parse("2026-12-05T10:00:00Z");
        Instant to = Instant.parse("2026-12-05T11:00:00Z");

        service.aggregateMetrics(serverId, "cpu.usage_percent", from, to, "5m");

        verify(serverService).get(serverId);
        verify(metricRepository).aggregateForServer(serverId, "cpu.usage_percent", from, to, "5 minutes");
    }
}
