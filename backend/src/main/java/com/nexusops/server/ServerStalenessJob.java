package com.nexusops.server;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ServerStalenessJob {
    private static final Logger log = LoggerFactory.getLogger(ServerStalenessJob.class);

    private final ServerRepository serverRepository;
    private final int multiplier;
    private final int minStaleSeconds;

    public ServerStalenessJob(
            ServerRepository serverRepository,
            @Value("${nexusops.server.staleness-multiplier:3}") int multiplier,
            @Value("${nexusops.server.min-stale-seconds:90}") int minStaleSeconds
    ) {
        this.serverRepository = serverRepository;
        this.multiplier = multiplier;
        this.minStaleSeconds = minStaleSeconds;
    }

    @Scheduled(fixedDelayString = "${nexusops.server.staleness-check-ms:30000}")
    public void run() {
        markStaleServers();
    }

    public int markStaleServers() {
        int updated = serverRepository.markStaleServersOffline(multiplier, minStaleSeconds);
        if (updated > 0) {
            log.info("Marked {} stale server(s) OFFLINE", updated);
        }
        return updated;
    }
}
