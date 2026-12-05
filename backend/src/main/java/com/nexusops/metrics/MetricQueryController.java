package com.nexusops.metrics;

import com.nexusops.shared.web.ApiResponse;
import com.nexusops.shared.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/servers/{serverId}/metrics")
public class MetricQueryController {
    private final MetricQueryService metricQueryService;

    public MetricQueryController(MetricQueryService metricQueryService) {
        this.metricQueryService = metricQueryService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public ApiResponse<List<MetricSample>> latest(
            @PathVariable UUID serverId,
            @RequestParam(defaultValue = "300") int limit,
            @RequestParam(required = false) String metricName,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            HttpServletRequest request
    ) {
        List<MetricSample> samples = (metricName == null || metricName.isBlank()) && from == null && to == null
                ? metricQueryService.findLatest(serverId, limit)
                : metricQueryService.findMetrics(serverId, metricName, from, to, limit);
        return ApiResponse.success(
                samples,
                (String) request.getAttribute(RequestIdFilter.HEADER)
        );
    }

    @GetMapping("/aggregated")
    @PreAuthorize("hasAnyRole('ADMIN', 'OPERATOR', 'VIEWER')")
    public ApiResponse<List<AggregatedMetricPoint>> aggregated(
            @PathVariable UUID serverId,
            @RequestParam(required = false) String metricName,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "5m") String bucket,
            HttpServletRequest request
    ) {
        return ApiResponse.success(
                metricQueryService.aggregateMetrics(serverId, metricName, from, to, bucket),
                (String) request.getAttribute(RequestIdFilter.HEADER)
        );
    }
}
