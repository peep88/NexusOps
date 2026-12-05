package com.nexusops.agent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

public class MetricBuffer {
    private final int maxSamples;
    private final Deque<Map<String, Object>> queue = new ArrayDeque<>();
    private long droppedCount;

    public MetricBuffer(int maxSamples) {
        if (maxSamples < 1) {
            throw new IllegalArgumentException("maxSamples must be positive");
        }
        this.maxSamples = maxSamples;
    }

    public synchronized int enqueue(List<Map<String, Object>> samples) {
        int evicted = 0;
        for (Map<String, Object> sample : samples) {
            if (queue.size() >= maxSamples) {
                queue.pollFirst();
                droppedCount++;
                evicted++;
            }
            queue.addLast(sample);
        }
        return evicted;
    }

    public synchronized List<Map<String, Object>> peekBatch(int maxBatchSize) {
        int count = Math.min(maxBatchSize, queue.size());
        List<Map<String, Object>> batch = new ArrayList<>(count);
        int index = 0;
        for (Map<String, Object> sample : queue) {
            if (index >= count) {
                break;
            }
            batch.add(sample);
            index++;
        }
        return batch;
    }

    public synchronized void removeFront(int count) {
        for (int i = 0; i < count && !queue.isEmpty(); i++) {
            queue.pollFirst();
        }
    }

    public synchronized int size() {
        return queue.size();
    }

    public synchronized long droppedCount() {
        return droppedCount;
    }
}
