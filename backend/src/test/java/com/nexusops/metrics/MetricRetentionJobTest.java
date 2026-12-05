package com.nexusops.metrics;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MetricRetentionJobTest {
    @Test
    void deletesInBoundedBatchesUntilPartialBatchReturned() {
        MetricRepository repository = mock(MetricRepository.class);
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC);
        Instant expectedCutoff = Instant.parse("2026-11-05T12:00:00Z");

        when(repository.deleteOlderThan(expectedCutoff, 100)).thenReturn(100, 42);

        MetricRetentionJob job = new MetricRetentionJob(repository, 30, 100, 5, fixedClock);
        int deleted = job.purgeExpiredSamples();

        assertEquals(142, deleted);
        verify(repository, times(2)).deleteOlderThan(expectedCutoff, 100);
    }

    @Test
    void capsDeletionAtMaxBatchesPerRun() {
        MetricRepository repository = mock(MetricRepository.class);
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC);
        Instant expectedCutoff = Instant.parse("2026-11-05T12:00:00Z");

        when(repository.deleteOlderThan(expectedCutoff, 100)).thenReturn(100);

        MetricRetentionJob job = new MetricRetentionJob(repository, 30, 100, 3, fixedClock);
        int deleted = job.purgeExpiredSamples();

        assertEquals(300, deleted);
        verify(repository, times(3)).deleteOlderThan(expectedCutoff, 100);
    }
}
