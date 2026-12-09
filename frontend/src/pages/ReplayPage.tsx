import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router-dom";
import { api, pct, when, type RunScore } from "../api";
import { PAGES } from "../labels";
import { Empty, PageIntro } from "../ui";

function ScoreRow({ s, onOpen, open }: { s: RunScore; onOpen?: () => void; open?: boolean }) {
  const running = s.status === "RUNNING";
  return (
    <tr className={open ? "selected-row" : ""}>
      <td>
        <strong>{s.reviewerId}</strong>
        <div className="muted small">{s.mode === "recorded" ? "what it actually said at the time" : `test #${s.runId} · ${when(s.startedAt)}`}</div>
      </td>
      <td className="strong">{running ? <span className="pill">running…</span> : pct(s.fileRecall)}</td>
      <td>{s.prs}{s.prsFailed > 0 && <span className="muted small"> ({s.prsFailed} couldn't run)</span>}</td>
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
  const canRun = d && d.replayers.length > 0 && d.caseCount > 0;

  return (
    <>
      <PageIntro title={PAGES.replay.title} question={PAGES.replay.question}
        actions={canRun ? <>
          <select aria-label="Bot to test" value={reviewer || d!.replayers[0]} onChange={(e) => setReviewer(e.target.value)}>
            {d!.replayers.map((r) => <option key={r}>{r}</option>)}
          </select>
          <select aria-label="How many past PRs" value={maxPrs} onChange={(e) => setMaxPrs(Number(e.target.value))}>
            {[10, 25, 50, 100].map((n) => <option key={n} value={n}>{n} past PRs</option>)}
          </select>
          <button onClick={() => start.mutate()} disabled={start.isPending}>Run test</button>
        </> : undefined}>
        <p>Like an exam with known answers. We take old pull requests that later needed a bug fix, show a bot only the original
          change (never the fix), and check whether it commented on the file that turned out to be buggy.</p>
        <p><strong>Bug files spotted</strong> is the main score. Read it together with <strong>comments per PR</strong>: a bot that
          comments on everything will "spot" a lot simply by guessing. <strong>Comments on a bug file</strong> shows how much of
          its output was on target.</p>
        <p>Your live bots appear too, scored on what they actually said back then, so you can compare like for like. Matching is
          by file, and AI models trained on public code may have seen the fix, so use these numbers to compare bots, not as exact truth.</p>
      </PageIntro>
      {start.error && <p className="error">{String(start.error)}</p>}

      {d && d.caseCount === 0 && (
        <section className="card">
          <Empty title="No past bugs to test on yet"
            why="The test questions come from bug fixes traced back to earlier PRs, which is the same search that powers 'Warnings that became bugs'."
            todo={<>Go to <Link to="/escapes">Warnings → bugs</Link> and click <strong>Look for new ones</strong>. If it still finds nothing, fetch more history.</>} />
        </section>
      )}
      {d && d.replayers.length === 0 && (
        <section className="card">
          <Empty title="No bot is set up for testing"
            why="Live bots comment on GitHub by themselves; to test one on old PRs, the dashboard needs a way to run it on demand."
            todo={<>Add one under <code>replayers:</code> in the config: the bundled rule-based baseline needs no setup, and a free local
              AI model works through Ollama. See the README, "Replay evaluation".</>} />
        </section>
      )}
      {d && d.caseCount > 0 && <p className="muted small">{d.caseCount} past pull requests available as test questions.</p>}

      {d && (d.recorded.length > 0 || d.runs.length > 0) && (
        <section className="card">
          <h2>Scores</h2>
          <div className="table-wrap">
            <table>
              <thead>
                <tr><th>Bot</th><th title="Buggy files the bot commented on ÷ all buggy files">Bug files spotted</th><th>Past PRs</th>
                  <th title="How many comments it made per PR">Comments per PR</th><th title="Share of its comments that were on a buggy file">Comments on a bug file</th><th /></tr>
              </thead>
              <tbody>
                {d.recorded.map((s) => <ScoreRow key={"rec-" + s.reviewerId} s={s} />)}
                {d.runs.map((s) => <ScoreRow key={s.runId} s={s} open={open === s.runId} onOpen={() => setOpen(s.runId)} />)}
              </tbody>
            </table>
          </div>
        </section>
      )}

      {detail.data && (
        <section className="card">
          <h2>Test #{detail.data.score.runId}: {detail.data.score.reviewerId}, question by question</h2>
          <div className="table-wrap">
            <table>
              <thead><tr><th>Past PR</th><th>File the bug fix changed</th><th>Spotted?</th><th>What the bot said</th></tr></thead>
              <tbody>
                {detail.data.results.map((r) => (
                  <tr key={`${r.repo}#${r.prNumber}:${r.path}`}>
                    <td>{r.repo} #{r.prNumber}</td><td><code>{r.path}</code></td>
                    <td><span className={`pill ${r.caught ? "good" : "bad"}`}>{r.caught ? "Yes" : "No"}</span></td>
                    <td className="small">{r.finding ?? ""}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {detail.data.results.length === 0 && <p className="muted">{detail.data.score.status === "RUNNING" ? "Running… results appear as each PR finishes." : "No results."}</p>}
        </section>
      )}
    </>
  );
}
