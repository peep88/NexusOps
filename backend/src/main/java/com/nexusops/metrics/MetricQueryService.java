package com.nexusops.metrics;

import com.nexusops.server.ServerService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class MetricQueryService {
    private static final int MAX_LIMIT = 1000;
    private static final Duration MAX_AGGREGATION_WINDOW = Duration.ofDays(31);
    private static final Map<String, String> BUCKET_INTERVALS = Map.of(
            "1m", "1 minute",
            "5m", "5 minutes",
            "15m", "15 minutes",
            "1h", "1 hour"
    );

    private final ServerService serverService;
    private final MetricRepository metricRepository;

    public MetricQueryService(ServerService serverService, MetricRepository metricRepository) {
        this.serverService = serverService;
        this.metricRepository = metricRepository;
    }

    public List<MetricSample> findLatest(UUID serverId, int limit) {
        validateLimit(limit);
        serverService.get(serverId);
        return metricRepository.findLatestForServer(serverId, limit);
    }

    public List<MetricSample> findMetrics(
            UUID serverId,
            String metricName,
            Instant from,
            Instant to,
            int limit
    ) {
        validateLimit(limit);
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'from' must not be after 'to'");
        }
        serverService.get(serverId);
        if ((metricName == null || metricName.isBlank()) && from == null && to == null) {
            return metricRepository.findLatestForServer(serverId, limit);
        }
        return metricRepository.findForServer(serverId, metricName, from, to, limit);
    }

    public List<AggregatedMetricPoint> aggregateMetrics(
            UUID serverId,
            String metricName,
            Instant from,
            Instant to,
            String bucket
    ) {
        String postgresInterval = BUCKET_INTERVALS.get(bucket);
        if (postgresInterval == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Bucket must be one of: 1m, 5m, 15m, 1h"
            );
        }
        Instant effectiveTo = to == null ? Instant.now() : to;
        Instant effectiveFrom = from == null ? effectiveTo.minus(Duration.ofHours(1)) : from;
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'from' must not be after 'to'");
        }
        if (Duration.between(effectiveFrom, effectiveTo).compareTo(MAX_AGGREGATION_WINDOW) > 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Aggregation time window cannot exceed 31 days"
            );
        }
        serverService.get(serverId);
        return metricRepository.aggregateForServer(
                serverId, metricName, effectiveFrom, effectiveTo, postgresInterval
        );
    }

    private void validateLimit(int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Metric limit must be between 1 and " + MAX_LIMIT
            );
        }
    }
}
