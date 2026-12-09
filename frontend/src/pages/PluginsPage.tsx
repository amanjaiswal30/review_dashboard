import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, when } from "../api";
import { PAGES, PLUGIN_KIND } from "../labels";
import { Empty, PageIntro } from "../ui";

const STATUS_LABEL: Record<string, string> = { OK: "Working", WARN: "Check", FAIL: "Not working" };

export default function PluginsPage() {
  const qc = useQueryClient();
  const plugins = useQuery({ queryKey: ["plugins"], queryFn: api.plugins });
  const sync = useQuery({ queryKey: ["sync"], queryFn: api.syncStatus, refetchInterval: 10_000 });
  const recheck = useMutation({ mutationFn: api.recheck, onSuccess: () => qc.invalidateQueries({ queryKey: ["plugins"] }) });
  const digest = useQuery({ queryKey: ["digest"], queryFn: api.digestPreview });
  const sendDigest = useMutation({ mutationFn: api.sendDigest });
  const syncNow = useMutation({ mutationFn: api.syncNow, onSuccess: () => qc.invalidateQueries({ queryKey: ["sync"] }) });
  const failing = plugins.data?.configured.filter((c) => c.report.status !== "OK") ?? [];

  return (
    <>
      <PageIntro title={PAGES.setup.title} question={PAGES.setup.question}
        actions={<>
          <button onClick={() => recheck.mutate()} disabled={recheck.isPending}>{recheck.isPending ? "Checking…" : "Re-check connections"}</button>
          <button onClick={() => syncNow.mutate()} disabled={syncNow.isPending}>{syncNow.isPending ? "Starting…" : "Fetch latest PRs"}</button>
        </>}>
        <p>Everything on this page comes from one settings file, <code>config/reviewlens.yaml</code>. To connect another code host,
          add another AI bot or send messages to Slack, add an entry there and restart. Passwords and tokens stay in
          <code>.env</code>, never in the settings file.</p>
        <p>PRs are fetched automatically every few minutes; <strong>Fetch latest PRs</strong> does it now.</p>
      </PageIntro>

      {plugins.data && (
        <div className={`banner ${failing.length ? "banner-bad" : "banner-good"}`}>
          {failing.length
            ? `${failing.length} connection${failing.length === 1 ? " needs" : "s need"} attention: see the red rows below.`
            : "Everything is connected and working."}
        </div>
      )}

      <section className="card">
        <h2>Connections</h2>
        <div className="table-wrap">
          <table>
            <thead><tr><th>Status</th><th>What it is</th><th>Name</th><th>Details</th><th>Checked</th></tr></thead>
            <tbody>
              {plugins.data?.configured.map((c) => (
                <tr key={`${c.port}:${c.id}`}>
                  <td><span className={`pill status-${c.report.status.toLowerCase()}`}>{STATUS_LABEL[c.report.status] ?? c.report.status}</span></td>
                  <td>{PLUGIN_KIND[c.port] ?? c.port}<div className="muted small mono">{c.type}</div></td>
                  <td className="strong">{c.id}</td>
                  <td>{c.report.summary}</td>
                  <td className="muted small">{when(c.checkedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      <section className="card">
        <h2>Fetching PRs</h2>
        <div className="table-wrap">
          <table>
            <thead><tr><th>Code host</th><th>Last fetched</th><th>PRs fetched</th><th>AI comments seen</th><th>Problems</th></tr></thead>
            <tbody>
              {sync.data?.map((s) => (
                <tr key={s.sourceId}>
                  <td className="strong">{s.sourceId}</td>
                  <td>{s.lastFinishedAt ? when(s.lastFinishedAt) : s.lastStartedAt ? "in progress…" : "not yet"}</td>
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
            <h2>Daily summary message</h2>
            <button onClick={() => sendDigest.mutate()} disabled={sendDigest.isPending}>
              {sendDigest.isPending ? "Sending…" : "Send now"}
            </button>
          </div>
          <p className="muted small">
            A short daily message for your team chat: PRs waiting more than {digest.data.settings.slaHours} hours for a review,
            PRs merged with serious AI warnings unanswered, new warnings that became bugs, and one line per bot.{" "}
            {digest.data.settings.enabled
              ? `Sent automatically (schedule: ${digest.data.settings.cron}, server time) to ${digest.data.settings.notifiers.length ? digest.data.settings.notifiers.join(", ") : "every message channel"}.`
              : "Not sent automatically yet: set digest.enabled: true in the settings file."}
          </p>
          {sendDigest.data && (
            <p className="small">{Object.entries(sendDigest.data).map(([k, v]) => `${k === "*" ? "Result" : k}: ${v}`).join(" · ")}</p>
          )}
          {sendDigest.error && <p className="error small">{String(sendDigest.error)}</p>}
          <p className="small muted">Preview:</p>
          <p><strong>{digest.data.digest.subject}</strong></p>
          {digest.data.digest.text
            ? <pre className="digest">{digest.data.digest.text}</pre>
            : <Empty title="Nothing to report right now" why="No PR is overdue, nothing risky was merged, and no new warnings became bugs." />}
        </section>
      )}

      {plugins.data && (
        <details className="card">
          <summary className="strong">What else can be plugged in?</summary>
          <p><span className="muted">Code hosts:</span> {plugins.data.availableTypes.sources.join(", ")}</p>
          <p><span className="muted">AI bots:</span> {plugins.data.availableTypes.reviewers.join(", ")}</p>
          <p><span className="muted">Message channels:</span> {plugins.data.availableTypes.notifiers.join(", ")}</p>
          {plugins.data.availableTypes.gates && <p><span className="muted">Merge checks:</span> {plugins.data.availableTypes.gates.join(", ")}</p>}
        </details>
      )}
    </>
  );
}
