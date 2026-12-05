package com.nexusops.agent;

public class AgentApplication {
    public static void main(String[] args) {
        AgentConfig config = AgentConfig.fromEnv();
        MetricCollector collector = new OshiMetricCollector();
        NexusOpsClient client = new NexusOpsClient(config);
        MetricBuffer buffer = new MetricBuffer(config.maxBufferSamples());

        AgentRunner runner = new AgentRunner(config, collector, client, buffer);
        Runtime.getRuntime().addShutdownHook(new Thread(runner::close));
        runner.start();
    }
}
