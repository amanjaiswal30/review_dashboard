import { useQuery } from "@tanstack/react-query";
import { Link, useParams } from "react-router-dom";
import { api, FindingView, OUTCOME_HELP, when } from "../api";

export default function PrPage() {
  const { id = "" } = useParams();
  const pr = useQuery({ queryKey: ["pr", id], queryFn: () => api.pr(id) });
  const gates = useQuery({ queryKey: ["pr-gates", id], queryFn: () => api.prGates(id) });
  const policies = useQuery({ queryKey: ["gates"], queryFn: api.gates });

  if (pr.isLoading) return <p className="muted">Loading…</p>;
  if (pr.isError || !pr.data) return <p className="error">Could not load this PR.</p>;
  const p = pr.data;

  const byReviewer = new Map<string, FindingView[]>();
  p.findings.forEach((f) => byReviewer.set(f.reviewerId, [...(byReviewer.get(f.reviewerId) ?? []), f]));

  return (
    <>
      <Link to="/">← Review queue</Link>
      <header className="page-head">
        <div>
          <div className="mono muted">{p.repo} #{p.number} · {p.source}</div>
          <h1>{p.title}</h1>
          <div className="pills">
            <span className="pill">{p.state}{p.draft ? " (draft)" : ""}</span>
            <span className="pill">{p.changedFiles} files · +{p.additions} −{p.deletions}</span>
            <span className={`pill ${p.ciState === "FAILURE" ? "risk-high" : p.ciState === "SUCCESS" ? "risk-low" : ""}`}>CI {p.ciState}</span>
          </div>
        </div>
        <a className="button" href={p.url} target="_blank" rel="noreferrer">Open on code host</a>
      </header>

      <div className="two-col">
        <section className="card grow">
          <h2>AI findings</h2>
          {byReviewer.size === 0 && <p className="muted">No AI reviewer findings on this PR.</p>}
          {[...byReviewer.entries()].map(([reviewer, findings]) => (
            <div key={reviewer} className="reviewer-group">
              <h3><Link to={`/reviewers/${encodeURIComponent(reviewer)}`}>{reviewer}</Link> <span className="muted small">{findings.filter((f) => f.outcome === "OPEN").length} open of {findings.length}</span></h3>
              <ul className="findings">
                {findings.map((f) => (
                  <li key={f.id} className={f.outcome === "OPEN" ? "" : "resolved"}>
                    <span className={`pill sev-${f.severity.toLowerCase()}`}>{f.severity}</span>
                    <span className={`pill out-${f.outcome.toLowerCase()}`} title={OUTCOME_HELP[f.outcome]}>{f.outcome}</span>
                    <span className="chip">{f.category}</span>
                    <a href={f.url} target="_blank" rel="noreferrer">{f.summary}</a>
                    <div className="mono muted small">{f.path ?? "(PR-level)"}{f.line ? `:${f.line}` : ""}</div>
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </section>

        <aside className="card side">
          <h2>People</h2>
          <p><span className="muted">Author:</span> {p.author}</p>
          <ul className="plain">
            {p.reviewers.map((r) => (
              <li key={r.login}>
                <strong>{r.login}</strong> — {r.state ?? (r.requested ? "requested, no response" : "–")}
                {r.respondedAt && <div className="muted small">first response {when(r.respondedAt)}</div>}
              </li>
            ))}
            {p.reviewers.length === 0 && <li className="muted">No human reviewers yet.</li>}
          </ul>
          {gates.data && gates.data.length > 0 && (
            <>
              <h2>Merge gate</h2>
              <ul className="plain">
                {gates.data.map((g) => {
                  const dry = policies.data?.[g.gateId]?.dryRun;
                  return (
                    <li key={g.gateId}>
                      <span className={`pill ${g.state === "FAILURE" ? "bad" : "good"}`}>{g.state === "FAILURE" ? "Would block" : "Passes"}</span>{" "}
                      <strong>{g.gateId}</strong>
                      <div className="small">{g.description}</div>
                      <div className="muted small">
                        {dry ? "dry run: not published" : g.published ? "published to the code host" : g.error ? `not published: ${g.error}` : "not published"}
                        {" · "}{when(g.decidedAt)}
                      </div>
                    </li>
                  );
                })}
              </ul>
            </>
          )}
          <h2>Timeline</h2>
          <ul className="plain small">
            <li>Created {when(p.createdAt)}</li>
            <li>Ready for review {when(p.readyAt)}</li>
            <li>First human review {when(p.firstReviewAt)}</li>
            {p.mergedAt && <li>Merged {when(p.mergedAt)}</li>}
          </ul>
        </aside>
      </div>
    </>
  );
}
