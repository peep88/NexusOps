import { afterEach, describe, expect, it, vi } from "vitest";
import {
  deleteServer,
  fetchServers,
  registerServer,
  revokeServerCredential,
  rotateServerCredential,
  updateServer
} from "./servers";

function jsonResponse(data: unknown) {
  return new Response(
    JSON.stringify({ data, meta: { requestId: "req-1" }, error: null }),
    { status: 200 }
  );
}

describe("servers API", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it("lists and registers servers with collection interval", async () => {
    const server = {
      id: "srv-1",
      name: "app-1",
      hostname: "app-1.local",
      environment: "production",
      description: null,
      status: "OFFLINE",
      agentId: "agent-1",
      lastSeenAt: null,
      collectionIntervalSeconds: 15
    };
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse([server]))
      .mockResolvedValueOnce(
        jsonResponse({ server, agentId: "agent-1", agentCredential: "nxs_secret" })
      );
    vi.stubGlobal("fetch", fetchMock);

    await expect(fetchServers("token-1")).resolves.toEqual([server]);
    const registered = await registerServer(
      {
        name: "app-1",
        hostname: "app-1.local",
        environment: "production",
        description: null,
        collectionIntervalSeconds: 15
      },
      "token-1"
    );

    expect(registered.agentCredential).toBe("nxs_secret");
    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      "/api/v1/servers",
      expect.objectContaining({ method: "POST" })
    );
  });

  it("updates, deletes, rotates, and revokes server credentials", async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse({ id: "srv-1", collectionIntervalSeconds: 20 }))
      .mockResolvedValueOnce(jsonResponse({ serverId: "srv-1", agentId: "agent-1", agentCredential: "nxs_2" }))
      .mockResolvedValueOnce(jsonResponse(null))
      .mockResolvedValueOnce(jsonResponse(null));
    vi.stubGlobal("fetch", fetchMock);

    await updateServer(
      "srv-1",
      {
        name: "app-1",
        hostname: "app-1.local",
        environment: "staging",
        description: "updated",
        collectionIntervalSeconds: 20
      },
      "token-1"
    );
    const rotated = await rotateServerCredential("srv-1", "token-1");
    await revokeServerCredential("srv-1", "token-1");
    await deleteServer("srv-1", "token-1");

    expect(rotated.agentCredential).toBe("nxs_2");
    expect(fetchMock).toHaveBeenNthCalledWith(
      1,
      "/api/v1/servers/srv-1",
      expect.objectContaining({ method: "PATCH" })
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      "/api/v1/servers/srv-1/credentials/rotate",
      expect.objectContaining({ method: "POST" })
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      3,
      "/api/v1/servers/srv-1/credentials/revoke",
      expect.objectContaining({ method: "POST" })
    );
    expect(fetchMock).toHaveBeenNthCalledWith(
      4,
      "/api/v1/servers/srv-1",
      expect.objectContaining({ method: "DELETE" })
    );
  });
});
