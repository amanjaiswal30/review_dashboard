import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, when } from "../api";

export default function PluginsPage() {
  const qc = useQueryClient();
  const plugins = useQuery({ queryKey: ["plugins"], queryFn: api.plugins });
  const sync = useQuery({ queryKey: ["sync"], queryFn: api.syncStatus, refetchInterval: 10_000 });
  const recheck = useMutation({ mutationFn: api.recheck, onSuccess: () => qc.invalidateQueries({ queryKey: ["plugins"] }) });
  const digest = useQuery({ queryKey: ["digest"], queryFn: api.digestPreview });
  const sendDigest = useMutation({ mutationFn: api.sendDigest });
  const syncNow = useMutation({ mutationFn: api.syncNow, onSuccess: () => qc.invalidateQueries({ queryKey: ["sync"] }) });

  return (
    <>
      <header className="page-head">
        <div>
          <h1>Plugins</h1>
          <p className="muted">Everything here comes from <code>config/reviewlens.yaml</code>. Add a code host or AI reviewer there and restart.</p>
        </div>
        <div className="actions">
          <button onClick={() => recheck.mutate()} disabled={recheck.isPending}>{recheck.isPending ? "Checking…" : "Re-run checks"}</button>
          <button onClick={() => syncNow.mutate()} disabled={syncNow.isPending}>Sync now</button>
        </div>
      </header>

      <section className="card">
        <h2>Configured</h2>
        <div className="table-wrap">
          <table>
            <thead><tr><th>Status</th><th>Kind</th><th>Id</th><th>Type</th><th>Self-check</th><th>Checked</th></tr></thead>
            <tbody>
              {plugins.data?.configured.map((c) => (
                <tr key={`${c.port}:${c.id}`}>
                  <td><span className={`pill status-${c.report.status.toLowerCase()}`}>{c.report.status}</span></td>
                  <td>{c.port.replace("SourceConnector", "Code host").replace("ReviewerAdapter", "AI reviewer")}</td>
                  <td className="strong">{c.id}</td>
                  <td className="mono">{c.type}</td>
                  <td>{c.report.summary}</td>
                  <td className="muted small">{when(c.checkedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      <section className="card">
        <h2>Sync</h2>
        <div className="table-wrap">
          <table>
            <thead><tr><th>Source</th><th>Last run</th><th>PRs synced</th><th>Findings seen</th><th>Last error</th></tr></thead>
            <tbody>
              {sync.data?.map((s) => (
                <tr key={s.sourceId}>
                  <td className="strong">{s.sourceId}</td>
                  <td>{when(s.lastFinishedAt)}</td>
                  <td>{s.prsSynced}</td>
                  <td>{s.findingsSeen}</td>
                  <td className={s.lastError ? "error" : "muted"}>{s.lastError ?? "none"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {digest.data && (
        <section className="card">
          <div className="row-between">
            <h2>Daily digest</h2>
            <button onClick={() => sendDigest.mutate()} disabled={sendDigest.isPending}>
              {sendDigest.isPending ? "Sending…" : "Send now"}
            </button>
          </div>
          <p className="muted small">
            {digest.data.settings.enabled
              ? `Scheduled: ${digest.data.settings.cron} (server time) to ${digest.data.settings.notifiers.length ? digest.data.settings.notifiers.join(", ") : "all notifiers"}.`
              : "Not scheduled. Set digest.enabled: true in the config to send it automatically."}{" "}
            Review SLA {digest.data.settings.slaHours}h.
          </p>
          {sendDigest.data && (
            <p className="small">{Object.entries(sendDigest.data).map(([k, v]) => `${k}: ${v}`).join(" · ")}</p>
          )}
          {sendDigest.error && <p className="error small">{String(sendDigest.error)}</p>}
          <p><strong>{digest.data.digest.subject}</strong></p>
          <pre className="digest">{digest.data.digest.text || "Nothing to report right now."}</pre>
        </section>
      )}

      {plugins.data && (
        <section className="card">
          <h2>Available plugin types</h2>
          <p><span className="muted">Code hosts:</span> {plugins.data.availableTypes.sources.join(", ")}</p>
          <p><span className="muted">AI reviewers:</span> {plugins.data.availableTypes.reviewers.join(", ")}</p>
          <p><span className="muted">Notifiers:</span> {plugins.data.availableTypes.notifiers.join(", ")}</p>
          {plugins.data.availableTypes.gates && (
            <p><span className="muted">Merge gates:</span> {plugins.data.availableTypes.gates.join(", ")}</p>
          )}
        </section>
      )}
    </>
  );
}
