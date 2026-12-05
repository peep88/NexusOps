package com.nexusops.agent;

import java.util.List;
import java.util.Map;

@FunctionalInterface
public interface MetricCollector {
    List<Map<String, Object>> collect();
}
