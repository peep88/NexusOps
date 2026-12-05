package com.nexusops.agent;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MetricBufferTest {
    @Test
    void evictsOldestSamplesWhenCapacityExceeded() {
        MetricBuffer buffer = new MetricBuffer(3);

        int evicted1 = buffer.enqueue(List.of(
                Map.of("id", 1),
                Map.of("id", 2),
                Map.of("id", 3)
        ));
        int evicted2 = buffer.enqueue(List.of(
                Map.of("id", 4),
                Map.of("id", 5)
        ));

        assertEquals(0, evicted1);
        assertEquals(2, evicted2);
        assertEquals(3, buffer.size());
        assertEquals(2, buffer.droppedCount());

        List<Map<String, Object>> batch = buffer.peekBatch(2);
        assertEquals(List.of(Map.of("id", 3), Map.of("id", 4)), batch);

        buffer.removeFront(2);
        assertEquals(1, buffer.size());
        assertEquals(List.of(Map.of("id", 5)), buffer.peekBatch(10));
    }
}
