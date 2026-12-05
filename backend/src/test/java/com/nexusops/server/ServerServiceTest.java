package com.nexusops.server;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServerServiceTest {
    private final ServerRepository serverRepository = mock(ServerRepository.class);
    private final AgentCredentialRepository credentialRepository = mock(AgentCredentialRepository.class);
    private final ServerService service = new ServerService(serverRepository, credentialRepository);

    @Test
    void registersServerWithCustomCollectionInterval() {
        ServerService.RegisteredServer registered = service.register(
                "web-1", "web-1.prod", "production", "Primary node", 15
        );

        assertEquals(15, registered.server().collectionIntervalSeconds());
        verify(serverRepository).insert(registered.server());
        verify(credentialRepository).insert(any(UUID.class), eq(registered.server().id()), anyString());
    }

    @Test
    void rejectsOutOfRangeCollectionInterval() {
        ResponseStatusException tooLow = assertThrows(
                ResponseStatusException.class,
                () -> service.register("web-1", "web-1.prod", "production", null, 4)
        );
        ResponseStatusException tooHigh = assertThrows(
                ResponseStatusException.class,
                () -> service.register("web-1", "web-1.prod", "production", null, 3601)
        );

        assertEquals(HttpStatus.BAD_REQUEST, tooLow.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, tooHigh.getStatusCode());
    }

    @Test
    void preservesExistingIntervalOnUpdateWhenOmitted() {
        UUID serverId = UUID.randomUUID();
        ServerRecord existing = new ServerRecord(
                serverId, "web-1", "web-1.prod", "production", null, "ONLINE", "agent-1", null, 20
        );
        when(serverRepository.findById(serverId)).thenReturn(existing);

        service.update(serverId, "web-1-renamed", "web-1.prod", "staging", "Updated", null);

        verify(serverRepository).update(serverId, "web-1-renamed", "web-1.prod", "staging", "Updated", 20);
    }
}
