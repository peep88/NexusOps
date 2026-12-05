import { act } from "react";
import { createRoot, Root } from "react-dom/client";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  CredentialRevealBanner,
  RegisterServerForm,
  ServerManagementPanel
} from "./ServerActions";
import { Server } from "./api/servers";

(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true;

function apiOk(data: unknown) {
  return new Response(
    JSON.stringify({ data, meta: { requestId: "req-1" }, error: null }),
    { status: 200 }
  );
}

function setInputValue(input: HTMLInputElement, value: string) {
  const descriptor = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value");
  descriptor?.set?.call(input, value);
  input.dispatchEvent(new Event("input", { bubbles: true }));
}

describe("ServerActions", () => {
  let container: HTMLDivElement;
  let root: Root;

  beforeEach(() => {
    container = document.createElement("div");
    document.body.appendChild(container);
    root = createRoot(container);
  });

  afterEach(async () => {
    await act(async () => {
      root.unmount();
    });
    container.remove();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it("registers a server and reveals one-time credentials", async () => {
    const registeredServer: Server = {
      id: "srv-1",
      name: "web-01",
      hostname: "web-01.internal",
      environment: "production",
      description: null,
      status: "OFFLINE",
      agentId: "agent-1",
      lastSeenAt: null,
      collectionIntervalSeconds: 20
    };
    const fetchMock = vi.fn().mockResolvedValueOnce(
      apiOk({
        server: registeredServer,
        agentId: "agent-1",
        agentCredential: "nxs_one_time_secret"
      })
    );
    vi.stubGlobal("fetch", fetchMock);

    const onRegistered = vi.fn();
    await act(async () => {
      root.render(<RegisterServerForm accessToken="jwt" onRegistered={onRegistered} />);
    });

    const openButton = container.querySelector("button")!;
    await act(async () => {
      openButton.click();
    });

    const inputs = container.querySelectorAll("input");
    await act(async () => {
      setInputValue(inputs[0], "web-01");
      setInputValue(inputs[1], "web-01.internal");
      setInputValue(inputs[2], "production");
      setInputValue(inputs[3], "20");
    });

    const form = container.querySelector("form")!;
    await act(async () => {
      form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
    });

    expect(onRegistered).toHaveBeenCalledWith(
      expect.objectContaining({ agentId: "agent-1", agentCredential: "nxs_one_time_secret" })
    );

    await act(async () => {
      root.render(
        <CredentialRevealBanner
          issued={{
            title: "Credentials for web-01",
            agentId: "agent-1",
            agentCredential: "nxs_one_time_secret"
          }}
          onDismiss={vi.fn()}
        />
      );
    });
    expect(container.textContent).toContain("agent-1");
    expect(container.textContent).toContain("nxs_one_time_secret");
  });

  it("supports admin delete confirmation flow", async () => {
    const server: Server = {
      id: "srv-1",
      name: "web-01",
      hostname: "web-01.internal",
      environment: "production",
      description: null,
      status: "ONLINE",
      agentId: "agent-1",
      lastSeenAt: null,
      collectionIntervalSeconds: 30
    };
    const fetchMock = vi.fn().mockResolvedValueOnce(apiOk(null));
    vi.stubGlobal("fetch", fetchMock);

    const onDeleted = vi.fn();
    await act(async () => {
      root.render(
        <ServerManagementPanel
          server={server}
          accessToken="jwt"
          canEdit={true}
          isAdmin={true}
          onUpdated={vi.fn()}
          onDeleted={onDeleted}
          onCredentialRotated={vi.fn()}
        />
      );
    });

    const deleteBtn = Array.from(container.querySelectorAll("button")).find(
      (b) => b.textContent === "Delete server"
    )!;
    await act(async () => {
      deleteBtn.click();
    });

    const confirmBtn = Array.from(container.querySelectorAll("button")).find(
      (b) => b.textContent === "Confirm delete"
    )!;
    await act(async () => {
      confirmBtn.click();
    });

    expect(onDeleted).toHaveBeenCalledWith("srv-1");
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/v1/servers/srv-1",
      expect.objectContaining({ method: "DELETE" })
    );
  });
});
