package com.nexusops.agent;

import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.GlobalMemory;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.hardware.NetworkIF;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class OshiMetricCollector implements MetricCollector {
    private final SystemInfo systemInfo;
    private final HardwareAbstractionLayer hardware;
    private final CentralProcessor processor;
    private long[] previousTicks;

    public OshiMetricCollector() {
        this.systemInfo = new SystemInfo();
        this.hardware = systemInfo.getHardware();
        this.processor = hardware.getProcessor();
        this.previousTicks = processor.getSystemCpuLoadTicks();
    }

    @Override
    public List<Map<String, Object>> collect() {
        Instant recordedAt = Instant.now();
        double cpuUsage = processor.getSystemCpuLoadBetweenTicks(previousTicks) * 100.0;
        previousTicks = processor.getSystemCpuLoadTicks();
        if (!Double.isFinite(cpuUsage)) {
            cpuUsage = 0.0;
        }

        GlobalMemory memory = hardware.getMemory();
        long memoryUsed = memory.getTotal() - memory.getAvailable();
        double memoryUsage = memory.getTotal() == 0
                ? 0.0 : memoryUsed * 100.0 / memory.getTotal();

        List<Map<String, Object>> samples = new ArrayList<>();
        samples.add(sample("cpu", "cpu.usage_percent", round(cpuUsage), "percent", recordedAt));
        samples.add(sample("memory", "memory.used_bytes", memoryUsed, "bytes", recordedAt));
        samples.add(sample("memory", "memory.usage_percent", round(memoryUsage), "percent", recordedAt));
        samples.add(sample("process", "process.count", systemInfo.getOperatingSystem().getProcessCount(), "count", recordedAt));

        long diskUsed = 0;
        long diskTotal = 0;
        for (var store : systemInfo.getOperatingSystem().getFileSystem().getFileStores()) {
            long usable = store.getUsableSpace();
            long total = store.getTotalSpace();
            diskUsed += total - usable;
            diskTotal += total;
        }
        double diskUsage = diskTotal == 0 ? 0.0 : diskUsed * 100.0 / diskTotal;
        samples.add(sample("disk", "disk.used_bytes", diskUsed, "bytes", recordedAt));
        samples.add(sample("disk", "disk.usage_percent", round(diskUsage), "percent", recordedAt));

        long rxBytes = 0;
        long txBytes = 0;
        for (NetworkIF network : hardware.getNetworkIFs()) {
            rxBytes += network.getBytesRecv();
            txBytes += network.getBytesSent();
        }
        samples.add(sample("network", "network.received_bytes", rxBytes, "bytes", recordedAt));
        samples.add(sample("network", "network.sent_bytes", txBytes, "bytes", recordedAt));
        return samples;
    }

    private static Map<String, Object> sample(
            String metricType,
            String metricName,
            Number value,
            String unit,
            Instant recordedAt
    ) {
        Map<String, Object> sample = new LinkedHashMap<>();
        sample.put("metricType", metricType);
        sample.put("metricName", metricName);
        sample.put("value", value);
        sample.put("unit", unit);
        sample.put("labels", Map.of());
        sample.put("recordedAt", recordedAt.toString());
        return sample;
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
