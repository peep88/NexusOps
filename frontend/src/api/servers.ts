import { request } from "./client";

export type Server = {
  id: string;
  name: string;
  hostname: string;
  environment: string;
  description: string | null;
  status: "ONLINE" | "OFFLINE" | "UNKNOWN";
  agentId: string;
  lastSeenAt: string | null;
  collectionIntervalSeconds: number;
};

export type ServerPayload = {
  name: string;
  hostname: string;
  environment: string;
  description: string | null;
  collectionIntervalSeconds: number;
};

export type RegisteredServer = {
  server: Server;
  agentId: string;
  agentCredential: string;
};

export type CredentialRotation = {
  serverId: string;
  agentId: string;
  agentCredential: string;
};

export async function fetchServers(accessToken: string): Promise<Server[]> {
  return request("/api/v1/servers", {
    headers: { Authorization: `Bearer ${accessToken}` }
  });
}

export async function registerServer(
  payload: ServerPayload,
  accessToken: string
): Promise<RegisteredServer> {
  return request("/api/v1/servers", {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json"
    },
    body: JSON.stringify(payload)
  });
}

export async function updateServer(
  serverId: string,
  payload: ServerPayload,
  accessToken: string
): Promise<Server> {
  return request(`/api/v1/servers/${encodeURIComponent(serverId)}`, {
    method: "PATCH",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json"
    },
    body: JSON.stringify(payload)
  });
}

export async function deleteServer(serverId: string, accessToken: string): Promise<void> {
  await request(`/api/v1/servers/${encodeURIComponent(serverId)}`, {
    method: "DELETE",
    headers: { Authorization: `Bearer ${accessToken}` }
  });
}

export async function rotateServerCredential(
  serverId: string,
  accessToken: string
): Promise<CredentialRotation> {
  return request(`/api/v1/servers/${encodeURIComponent(serverId)}/credentials/rotate`, {
    method: "POST",
    headers: { Authorization: `Bearer ${accessToken}` }
  });
}

export async function revokeServerCredential(serverId: string, accessToken: string): Promise<void> {
  await request(`/api/v1/servers/${encodeURIComponent(serverId)}/credentials/revoke`, {
    method: "POST",
    headers: { Authorization: `Bearer ${accessToken}` }
  });
}
