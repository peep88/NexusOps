package com.nexusops.agent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class AgentRunner implements AutoCloseable {
    static final int MAX_BATCH_SIZE = 1000;

    private final AgentConfig config;
    private final MetricCollector collector;
    private final NexusOpsClient client;
    private final MetricBuffer buffer;
    private final ScheduledExecutorService scheduler;
    private final Clock clock;

    private volatile int currentIntervalSeconds;
    private volatile Instant lastConfigPollAt = Instant.EPOCH;
    private ScheduledFuture<?> scheduledTask;
    private boolean closed;

    public AgentRunner(
            AgentConfig config,
            MetricCollector collector,
            NexusOpsClient client,
            MetricBuffer buffer
    ) {
        this(config, collector, client, buffer, Executors.newSingleThreadScheduledExecutor(), Clock.systemUTC());
    }

    AgentRunner(
            AgentConfig config,
            MetricCollector collector,
            NexusOpsClient client,
            MetricBuffer buffer,
            ScheduledExecutorService scheduler,
            Clock clock
    ) {
        this.config = config;
        this.collector = collector;
        this.client = client;
        this.buffer = buffer;
        this.scheduler = scheduler;
        this.clock = clock;
        this.currentIntervalSeconds = config.collectionIntervalSeconds();
    }

    public synchronized void start() {
        pollConfigIfDue(true);
        runCycle();
        scheduleAt(currentIntervalSeconds, currentIntervalSeconds);
    }

    public synchronized void runCycle() {
        if (closed) {
            return;
        }
        try {
            List<Map<String, Object>> samples = collector.collect();
            if (!samples.isEmpty()) {
                int evicted = buffer.enqueue(samples);
                if (evicted > 0) {
                    System.err.println("Metric buffer full; evicted " + evicted + " oldest sample(s)");
                }
            }
            flushBuffer(samples.isEmpty());
        } catch (Exception exception) {
            System.err.println("Metric collection failed: " + exception.getMessage());
        }
        pollConfigIfDue(false);
    }

    public int currentIntervalSeconds() {
        return currentIntervalSeconds;
    }

    private void flushBuffer(boolean sendHeartbeatWhenEmpty) {
        if (buffer.size() == 0) {
            if (sendHeartbeatWhenEmpty) {
                try {
                    client.sendHeartbeat();
                } catch (NexusOpsClient.AgentDeliveryException exception) {
                    System.err.println("Heartbeat failed: " + exception.getMessage());
                }
            }
            return;
        }

        int totalSent = 0;
        while (buffer.size() > 0) {
            List<Map<String, Object>> batch = buffer.peekBatch(MAX_BATCH_SIZE);
            try {
                client.sendMetrics(batch);
                buffer.removeFront(batch.size());
                totalSent += batch.size();
            } catch (NexusOpsClient.NonRetryableAgentException exception) {
                System.err.println("Non-retryable delivery failure (" + exception.statusCode() + "): "
                        + exception.getMessage());
                if (exception.dropBatch()) {
                    buffer.removeFront(batch.size());
                    continue;
                }
                break;
            } catch (NexusOpsClient.AgentDeliveryException exception) {
                System.err.println("Delivery failed (" + buffer.size() + " sample(s) buffered): "
                        + exception.getMessage());
                break;
            }
        }
        if (totalSent > 0) {
            System.out.println("NexusOps agent sent " + totalSent + " metric samples"
                    + (buffer.size() > 0 ? " (" + buffer.size() + " remaining in buffer)" : ""));
        }
    }

    void pollConfigIfDue(boolean force) {
        Instant now = clock.instant();
        if (!force && Duration.between(lastConfigPollAt, now).getSeconds() < config.configPollSeconds()) {
            return;
        }
        lastConfigPollAt = now;
        OptionalInt remoteInterval = client.fetchConfig();
        if (remoteInterval.isEmpty()) {
            return;
        }
        int nextInterval = remoteInterval.getAsInt();
        if (nextInterval < AgentConfig.MIN_INTERVAL_SECONDS || nextInterval > AgentConfig.MAX_INTERVAL_SECONDS) {
            System.err.println("Ignoring out-of-range remote collection interval: " + nextInterval);
            return;
        }
        if (nextInterval != currentIntervalSeconds) {
            System.out.println("Updating collection interval from " + currentIntervalSeconds
                    + "s to " + nextInterval + "s");
            currentIntervalSeconds = nextInterval;
            if (scheduledTask != null) {
                scheduleAt(nextInterval, nextInterval);
            }
        }
    }

    private void scheduleAt(long initialDelaySeconds, long periodSeconds) {
        if (scheduledTask != null) {
            scheduledTask.cancel(false);
        }
        scheduledTask = scheduler.scheduleAtFixedRate(
                this::runCycle,
                initialDelaySeconds,
                periodSeconds,
                TimeUnit.SECONDS
        );
    }

    @Override
    public synchronized void close() {
        closed = true;
        if (scheduledTask != null) {
            scheduledTask.cancel(false);
        }
        scheduler.shutdownNow();
    }
}
