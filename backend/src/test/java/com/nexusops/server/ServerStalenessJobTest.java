package com.nexusops.server;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServerStalenessJobTest {
    @Test
    void delegatesStaleServerSweepWithConfiguredThresholds() {
        ServerRepository repository = mock(ServerRepository.class);
        when(repository.markStaleServersOffline(3, 90)).thenReturn(2);

        ServerStalenessJob job = new ServerStalenessJob(repository, 3, 90);
        int updated = job.markStaleServers();

        assertEquals(2, updated);
        verify(repository).markStaleServersOffline(3, 90);
    }
}
