package com.nexusops.metrics;

import java.math.BigDecimal;
import java.time.Instant;

public record AggregatedMetricPoint(
        String metricType,
        String metricName,
        String unit,
        Instant bucketStart,
        BigDecimal avg,
        BigDecimal min,
        BigDecimal max,
        long sampleCount
) {}
