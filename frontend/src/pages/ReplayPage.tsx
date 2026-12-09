import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { api, pct, when, type RunScore } from "../api";

function ScoreRow({ s, onOpen }: { s: RunScore; onOpen?: () => void }) {
  return (
    <tr>
      <td>
        <strong>{s.reviewerId}</strong>
        <div className="muted small">{s.mode === "recorded" ? "what it said at the time" : `replay #${s.runId} · ${when(s.startedAt)}`}</div>
      </td>
      <td>{s.status === "RUNNING" ? <span className="pill">running…</span> : pct(s.fileRecall)}</td>
      <td>{pct(s.prRecall)}</td>
      <td>{s.prs}{s.prsFailed > 0 && <span className="muted small"> ({s.prsFailed} failed)</span>}</td>
      <td>{s.findingsPerPr ?? "–"}</td>
      <td>{pct(s.onTargetShare)}</td>
      <td>{onOpen && <button onClick={onOpen}>Details</button>}{s.error && <div className="error small">{s.error}</div>}</td>
    </tr>
  );
}

export default function ReplayPage() {
  const qc = useQueryClient();
  const overview = useQuery({
    queryKey: ["eval"],
    queryFn: api.evalOverview,
    refetchInterval: (q) => (q.state.data?.runs.some((r) => r.status === "RUNNING") ? 5000 : false),
  });
  const [reviewer, setReviewer] = useState("");
  const [maxPrs, setMaxPrs] = useState(25);
  const [open, setOpen] = useState<number | null>(null);
  const start = useMutation({
    mutationFn: () => api.startEval(reviewer || overview.data!.replayers[0], maxPrs),
    onSuccess: (r) => { setOpen(r.runId); qc.invalidateQueries({ queryKey: ["eval"] }); },
  });
  const detail = useQuery({ queryKey: ["eval-run", open], queryFn: () => api.evalRun(open!), enabled: open !== null,
    refetchInterval: (q) => (q.state.data?.score.status === "RUNNING" ? 5000 : false) });
  const d = overview.data;

  return (
    <>
      <header className="page-head">
        <div>
          <h1>Replay evaluation</h1>
          <p className="muted">
            Past PRs that later needed a bug fix are replayed through a reviewer, which sees only the original diff.
            It <em>catches</em> a case when it flags a file the fix had to change. {d && <>Cases available: <strong>{d.caseCount}</strong> PRs.</>}
          </p>
        </div>
        {d && d.replayers.length > 0 && (
          <div className="actions">
            <select value={reviewer || d.replayers[0]} onChange={(e) => setReviewer(e.target.value)}>
              {d.replayers.map((r) => <option key={r}>{r}</option>)}
            </select>
            <select value={maxPrs} onChange={(e) => setMaxPrs(Number(e.target.value))}>
              {[10, 25, 50, 100].map((n) => <option key={n} value={n}>{n} PRs</option>)}
            </select>
            <button onClick={() => start.mutate()} disabled={start.isPending || d.caseCount === 0}>Run replay</button>
          </div>
        )}
      </header>
      {start.error && <p className="error">{String(start.error)}</p>}

      {d && d.caseCount === 0 && (
        <section className="card"><p className="muted">No eval cases yet. They come from escape detection: enable <code>escapes</code> in the config and run it once (Escapes page).</p></section>
      )}
      {d && d.replayers.length === 0 && (
        <section className="card"><p className="muted">No replayable reviewer configured. Add one under <code>replayers:</code> (type <code>command-replay</code>), for example the bundled heuristic baseline or a local model through Ollama. See the README.</p></section>
      )}

      {d && (
        <section className="card">
          <h2>Scores</h2>
          <table>
            <thead>
              <tr><th>Reviewer</th><th title="buggy files flagged ÷ buggy files">File recall</th><th title="PRs with at least one buggy file flagged">PR recall</th>
                <th>PRs</th><th>Findings / PR</th><th title="share of findings that were on a buggy file">On target</th><th /></tr>
            </thead>
            <tbody>
              {d.recorded.map((s) => <ScoreRow key={"rec-" + s.reviewerId} s={s} />)}
              {d.runs.map((s) => <ScoreRow key={s.runId} s={s} onOpen={() => setOpen(s.runId)} />)}
              {d.recorded.length === 0 && d.runs.length === 0 && <tr><td colSpan={7} className="muted">Nothing scored yet.</td></tr>}
            </tbody>
          </table>
          <p className="muted small">Recall is a lower bound: a fix touching a file doesn't mean every change there was the bug, and a reviewer
            may flag the right file for the wrong reason. Compare reviewers on the same cases; read the details before trusting a number.
            Models trained on public code may have seen the later fix.</p>
        </section>
      )}

      {detail.data && (
        <section className="card">
          <h2>Run #{detail.data.score.runId}: {detail.data.score.reviewerId}</h2>
          <table>
            <thead><tr><th>PR</th><th>File the fix changed</th><th>Caught</th><th>Finding</th></tr></thead>
            <tbody>
              {detail.data.results.map((r) => (
                <tr key={`${r.repo}#${r.prNumber}:${r.path}`}>
                  <td>{r.repo}#{r.prNumber}</td><td><code>{r.path}</code></td>
                  <td><span className={`pill ${r.caught ? "good" : "bad"}`}>{r.caught ? "yes" : "no"}</span></td>
                  <td className="small">{r.finding ?? ""}</td>
                </tr>
              ))}
              {detail.data.results.length === 0 && <tr><td colSpan={4} className="muted">{detail.data.score.status === "RUNNING" ? "Running…" : "No results."}</td></tr>}
            </tbody>
          </table>
        </section>
      )}
    </>
  );
}
