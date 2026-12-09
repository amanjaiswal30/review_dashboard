import { useQuery } from "@tanstack/react-query";
import { Link, useParams } from "react-router-dom";
import { api, FindingView, when } from "../api";
import { PAGES } from "../labels";
import { Empty, OutcomeBadge, SeverityBadge } from "../ui";

const STATE_LABEL: Record<string, string> = { OPEN: "Open", MERGED: "Merged", CLOSED: "Closed without merging" };
const CI_LABEL: Record<string, string> = { SUCCESS: "Tests passing", FAILURE: "Tests failing", PENDING: "Tests running", NONE: "No test results" };

export default function PrPage() {
  const { id = "" } = useParams();
  const pr = useQuery({ queryKey: ["pr", id], queryFn: () => api.pr(id) });
  const gates = useQuery({ queryKey: ["pr-gates", id], queryFn: () => api.prGates(id) });
  const policies = useQuery({ queryKey: ["gates"], queryFn: api.gates });

  if (pr.isLoading) return <p className="muted">Loading…</p>;
  if (pr.isError || !pr.data) return <p className="error">Could not load this pull request.</p>;
  const p = pr.data;

  const byReviewer = new Map<string, FindingView[]>();
  p.findings.forEach((f) => byReviewer.set(f.reviewerId, [...(byReviewer.get(f.reviewerId) ?? []), f]));

  return (
    <>
      <Link to="/">← {PAGES.queue.title}</Link>
      <header className="page-head">
        <div className="page-intro">
          <div className="muted small">{p.repo} #{p.number} · by {p.author}</div>
          <h1>{p.title}</h1>
          <div className="pills">
            <span className="pill">{STATE_LABEL[p.state] ?? p.state}{p.draft ? " (draft)" : ""}</span>
            <span className="pill">{p.changedFiles} files · +{p.additions} −{p.deletions} lines</span>
            <span className={`pill ${p.ciState === "FAILURE" ? "risk-high" : p.ciState === "SUCCESS" ? "risk-low" : ""}`}>{CI_LABEL[p.ciState] ?? p.ciState}</span>
          </div>
        </div>
        <a className="button" href={p.url} target="_blank" rel="noreferrer">Open on GitHub</a>
      </header>

      <div className="two-col">
        <section className="card grow">
          <h2>What the AI bots said, and what happened</h2>
          {byReviewer.size === 0 && <Empty title="No AI comments on this pull request" why="None of the configured bots commented here." />}
          {[...byReviewer.entries()].map(([reviewer, findings]) => (
            <div key={reviewer} className="reviewer-group">
              <h3><Link to={`/reviewers/${encodeURIComponent(reviewer)}`}>{reviewer}</Link>{" "}
                <span className="muted small">{findings.length} comment{findings.length === 1 ? "" : "s"}, {findings.filter((f) => f.outcome === "OPEN").length} waiting</span></h3>
              <ul className="findings">
                {findings.map((f) => (
                  <li key={f.id} className={f.outcome === "OPEN" ? "" : "resolved"}>
                    <SeverityBadge severity={f.severity} />
                    <OutcomeBadge outcome={f.outcome} />
                    <span className="chip">{f.category}</span>
                    <a href={f.url} target="_blank" rel="noreferrer">{f.summary}</a>
                    <div className="mono muted small">{f.path ?? "whole PR"}{f.line ? ` line ${f.line}` : ""}</div>
                  </li>
                ))}
              </ul>
            </div>
          ))}
          {byReviewer.size > 0 && <p className="muted small">Hover a label to see what it means.</p>}
        </section>

        <aside className="card side">
          {gates.data && gates.data.length > 0 && (
            <>
              <h2>Merge check</h2>
              <ul className="plain">
                {gates.data.map((g) => {
                  const trial = policies.data?.[g.gateId]?.dryRun;
                  return (
                    <li key={g.gateId}>
                      <span className={`pill ${g.state === "FAILURE" ? "bad" : "good"}`}>{g.state === "FAILURE" ? "Would block merging" : "OK to merge"}</span>
                      <div className="small">{g.description}</div>
                      <div className="muted small">
                        {trial ? "Trial mode: only shown here, not on GitHub"
                          : g.published ? "Shown on the PR on GitHub" : g.error ? `Couldn't post to GitHub: ${g.error}` : "Not posted yet"}
                        {" · "}{when(g.decidedAt)}
                      </div>
                    </li>
                  );
                })}
              </ul>
            </>
          )}
          <h2>People</h2>
          <ul className="plain">
            {p.reviewers.map((r) => (
              <li key={r.login}>
                <strong>{r.login}</strong> — {r.respondedAt ? (r.state ?? "reviewed").toLowerCase() : r.requested ? "asked, hasn't reviewed yet" : "–"}
                {r.respondedAt && <div className="muted small">first reviewed {when(r.respondedAt)}</div>}
              </li>
            ))}
            {p.reviewers.length === 0 && <li className="muted">No human reviewers yet.</li>}
          </ul>
          <h2>Timeline</h2>
          <ul className="plain small">
            <li>Opened {when(p.createdAt)}</li>
            {p.readyAt && <li>Marked ready for review {when(p.readyAt)}</li>}
            <li>First human review {p.firstReviewAt ? when(p.firstReviewAt) : "not yet"}</li>
            {p.mergedAt && <li>Merged {when(p.mergedAt)}</li>}
          </ul>
        </aside>
      </div>
    </>
  );
}
