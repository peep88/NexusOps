import { FormEvent, useState } from "react";
import {
  CredentialRotation,
  deleteServer,
  RegisteredServer,
  registerServer,
  revokeServerCredential,
  rotateServerCredential,
  Server,
  ServerPayload,
  updateServer
} from "./api/servers";

export type IssuedCredential = {
  title: string;
  agentId: string;
  agentCredential: string;
};

export function CredentialRevealBanner({
  issued,
  onDismiss
}: {
  issued: IssuedCredential;
  onDismiss: () => void;
}) {
  const [copied, setCopied] = useState(false);

  async function copyEnvSnippet() {
    const snippet = `NEXUSOPS_AGENT_ID=${issued.agentId}\nNEXUSOPS_AGENT_CREDENTIAL=${issued.agentCredential}`;
    try {
      await navigator.clipboard?.writeText(snippet);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }

  return (
    <div className="credential-banner" role="status">
      <div className="section-heading">
        <div>
          <h3>{issued.title}</h3>
          <p>Store these agent credentials now. The plaintext secret will not be shown again.</p>
        </div>
        <button type="button" className="secondary-button" onClick={onDismiss}>
          Dismiss
        </button>
      </div>
      <dl className="credential-grid">
        <div>
          <dt>Agent ID</dt>
          <dd><code>{issued.agentId}</code></dd>
        </div>
        <div>
          <dt>Agent Credential</dt>
          <dd><code>{issued.agentCredential}</code></dd>
        </div>
      </dl>
      <button type="button" className="secondary-button" onClick={copyEnvSnippet}>
        {copied ? "Copied env snippet" : "Copy agent env snippet"}
      </button>
    </div>
  );
}

export function RegisterServerForm({
  accessToken,
  onRegistered
}: {
  accessToken: string;
  onRegistered: (result: RegisteredServer) => void;
}) {
  const [open, setOpen] = useState(false);
  const [name, setName] = useState("");
  const [hostname, setHostname] = useState("");
  const [environment, setEnvironment] = useState("production");
  const [description, setDescription] = useState("");
  const [intervalSeconds, setIntervalSeconds] = useState("30");
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      const payload: ServerPayload = {
        name,
        hostname,
        environment,
        description: description.trim() === "" ? null : description,
        collectionIntervalSeconds: Number(intervalSeconds)
      };
      const result = await registerServer(payload, accessToken);
      onRegistered(result);
      setName("");
      setHostname("");
      setDescription("");
      setIntervalSeconds("30");
      setOpen(false);
    } catch (reason: unknown) {
      setError(reason instanceof Error ? reason.message : "Failed to register server");
    } finally {
      setSubmitting(false);
    }
  }

  if (!open) {
    return (
      <button type="button" onClick={() => setOpen(true)}>
        Register server
      </button>
    );
  }

  return (
    <form className="server-form" onSubmit={submit} aria-label="Register server">
      <h3>Register server</h3>
      <div className="form-grid">
        <label>
          Name
          <input value={name} onChange={(e) => setName(e.target.value)} required maxLength={120} />
        </label>
        <label>
          Hostname
          <input value={hostname} onChange={(e) => setHostname(e.target.value)} required maxLength={255} />
        </label>
        <label>
          Environment
          <input value={environment} onChange={(e) => setEnvironment(e.target.value)} required maxLength={80} />
        </label>
        <label>
          Collection interval (s)
          <input
            type="number"
            min={5}
            max={3600}
            value={intervalSeconds}
            onChange={(e) => setIntervalSeconds(e.target.value)}
            required
          />
        </label>
      </div>
      <label>
        Description
        <input value={description} onChange={(e) => setDescription(e.target.value)} maxLength={500} />
      </label>
      {error ? <p className="error">{error}</p> : null}
      <div className="button-row">
        <button type="submit" disabled={submitting}>
          {submitting ? "Registering…" : "Create server"}
        </button>
        <button type="button" className="secondary-button" onClick={() => setOpen(false)}>
          Cancel
        </button>
      </div>
    </form>
  );
}

export function ServerManagementPanel({
  server,
  accessToken,
  canEdit,
  isAdmin,
  onUpdated,
  onDeleted,
  onCredentialRotated
}: {
  server: Server;
  accessToken: string;
  canEdit: boolean;
  isAdmin: boolean;
  onUpdated: (updated: Server) => void;
  onDeleted: (serverId: string) => void;
  onCredentialRotated: (rotation: CredentialRotation, serverName: string) => void;
}) {
  const [editing, setEditing] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [name, setName] = useState(server.name);
  const [hostname, setHostname] = useState(server.hostname);
  const [environment, setEnvironment] = useState(server.environment);
  const [description, setDescription] = useState(server.description ?? "");
  const [intervalSeconds, setIntervalSeconds] = useState(String(server.collectionIntervalSeconds));
  const [busy, setBusy] = useState(false);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  if (!canEdit && !isAdmin) {
    return null;
  }

  async function saveEdit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    setStatusMessage(null);
    try {
      const updated = await updateServer(
        server.id,
        {
          name,
          hostname,
          environment,
          description: description.trim() === "" ? null : description,
          collectionIntervalSeconds: Number(intervalSeconds)
        },
        accessToken
      );
      onUpdated(updated);
      setEditing(false);
      setStatusMessage("Server configuration updated.");
    } catch (reason: unknown) {
      setError(reason instanceof Error ? reason.message : "Failed to update server");
    } finally {
      setBusy(false);
    }
  }

  async function handleRotate() {
    setBusy(true);
    setError(null);
    setStatusMessage(null);
    try {
      const rotation = await rotateServerCredential(server.id, accessToken);
      onCredentialRotated(rotation, server.name);
    } catch (reason: unknown) {
      setError(reason instanceof Error ? reason.message : "Failed to rotate credential");
    } finally {
      setBusy(false);
    }
  }

  async function handleRevoke() {
    setBusy(true);
    setError(null);
    setStatusMessage(null);
    try {
      await revokeServerCredential(server.id, accessToken);
      setStatusMessage("Active agent credentials revoked.");
    } catch (reason: unknown) {
      setError(reason instanceof Error ? reason.message : "Failed to revoke credential");
    } finally {
      setBusy(false);
    }
  }

  async function handleDelete() {
    setBusy(true);
    setError(null);
    try {
      await deleteServer(server.id, accessToken);
      onDeleted(server.id);
    } catch (reason: unknown) {
      setError(reason instanceof Error ? reason.message : "Failed to delete server");
      setBusy(false);
    }
  }

  return (
    <div className="server-admin-panel">
      <div className="button-row">
        {canEdit ? (
          <button
            type="button"
            className="secondary-button"
            disabled={busy}
            onClick={() => {
              setEditing((prev) => !prev);
              setError(null);
            }}
          >
            {editing ? "Close edit" : "Edit server"}
          </button>
        ) : null}
        {isAdmin ? (
          <>
            <button type="button" className="secondary-button" disabled={busy} onClick={handleRotate}>
              Rotate credential
            </button>
            <button type="button" className="secondary-button" disabled={busy} onClick={handleRevoke}>
              Revoke credential
            </button>
            {!confirmDelete ? (
              <button
                type="button"
                className="danger-button"
                disabled={busy}
                onClick={() => setConfirmDelete(true)}
              >
                Delete server
              </button>
            ) : (
              <>
                <button type="button" className="danger-button" disabled={busy} onClick={handleDelete}>
                  Confirm delete
                </button>
                <button
                  type="button"
                  className="secondary-button"
                  disabled={busy}
                  onClick={() => setConfirmDelete(false)}
                >
                  Cancel
                </button>
              </>
            )}
          </>
        ) : null}
      </div>

      {statusMessage ? <p className="success">{statusMessage}</p> : null}
      {error ? <p className="error">{error}</p> : null}

      {editing ? (
        <form className="server-form" onSubmit={saveEdit} aria-label="Edit server">
          <div className="form-grid">
            <label>
              Name
              <input value={name} onChange={(e) => setName(e.target.value)} required maxLength={120} />
            </label>
            <label>
              Hostname
              <input value={hostname} onChange={(e) => setHostname(e.target.value)} required maxLength={255} />
            </label>
            <label>
              Environment
              <input value={environment} onChange={(e) => setEnvironment(e.target.value)} required maxLength={80} />
            </label>
            <label>
              Collection interval (s)
              <input
                type="number"
                min={5}
                max={3600}
                value={intervalSeconds}
                onChange={(e) => setIntervalSeconds(e.target.value)}
                required
              />
            </label>
          </div>
          <label>
            Description
            <input value={description} onChange={(e) => setDescription(e.target.value)} maxLength={500} />
          </label>
          <button type="submit" disabled={busy}>
            {busy ? "Saving…" : "Save changes"}
          </button>
        </form>
      ) : null}
    </div>
  );
}
