package com.nexusops.metrics;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Component
public class MetricRetentionJob {
    private static final Logger log = LoggerFactory.getLogger(MetricRetentionJob.class);

    private final MetricRepository metricRepository;
    private final int retentionDays;
    private final int batchSize;
    private final int maxBatchesPerRun;
    private final Clock clock;

    @Autowired
    public MetricRetentionJob(
            MetricRepository metricRepository,
            @Value("${nexusops.metrics.retention-days:30}") int retentionDays,
            @Value("${nexusops.metrics.retention-batch-size:10000}") int batchSize,
            @Value("${nexusops.metrics.retention-max-batches-per-run:20}") int maxBatchesPerRun
    ) {
        this(metricRepository, retentionDays, batchSize, maxBatchesPerRun, Clock.systemUTC());
    }

    MetricRetentionJob(
            MetricRepository metricRepository,
            int retentionDays,
            int batchSize,
            int maxBatchesPerRun,
            Clock clock
    ) {
        this.metricRepository = metricRepository;
        this.retentionDays = retentionDays;
        this.batchSize = batchSize;
        this.maxBatchesPerRun = maxBatchesPerRun;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${nexusops.metrics.retention-check-ms:3600000}")
    public void run() {
        purgeExpiredSamples();
    }

    public int purgeExpiredSamples() {
        if (retentionDays <= 0) {
            return 0;
        }
        Instant cutoff = clock.instant().minus(Duration.ofDays(retentionDays));
        int totalDeleted = 0;
        for (int batch = 0; batch < maxBatchesPerRun; batch++) {
            int deleted = metricRepository.deleteOlderThan(cutoff, batchSize);
            totalDeleted += deleted;
            if (deleted < batchSize) {
                break;
            }
        }
        if (totalDeleted > 0) {
            log.info("Purged {} metric sample(s) older than {} day(s)", totalDeleted, retentionDays);
        }
        return totalDeleted;
    }
}
