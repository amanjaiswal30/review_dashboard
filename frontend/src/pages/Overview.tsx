import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { api, hours } from "../api";

const FILTERS = ["repo", "author", "reviewer"] as const;

export default function Overview() {
  const [params, setParams] = useSearchParams();
  const filters = Object.fromEntries(FILTERS.map((k) => [k, params.get(k) ?? ""]));
  const summary = useQuery({ queryKey: ["summary"], queryFn: api.summary });
  const queue = useQuery({ queryKey: ["queue", filters], queryFn: () => api.queue(filters) });

  const setFilter = (key: string, value: string) => {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value); else next.delete(key);
    setParams(next, { replace: true });
  };

  const s = summary.data;
  return (
    <>
      <header className="page-head">
        <div>
          <h1>Review queue</h1>
          <p className="muted">Open PRs ranked by hours waiting × risk. Refreshes every minute.</p>
        </div>
      </header>

      <section className="kpis" aria-label="Key numbers">
        <Kpi label="Open PRs" value={s ? String(s.openPrs) : "…"} />
        <Kpi label={`Median time to first review (${s?.windowDays ?? 14}d)`} value={s ? hours(s.medianHoursToFirstReview) : "…"} />
        <Kpi label={`Merged with open high findings (${s?.windowDays ?? 14}d)`} value={s ? String(s.mergedWithOpenHigh) : "…"} />
        <Kpi label="AI reviewers reporting" value={s ? String(s.reviewers.length) : "…"} />
      </section>

      <section className="card">
        <div className="filters">
          {FILTERS.map((k) => (
            <label key={k}>
              <span>{k}</span>
              <input value={filters[k]} placeholder={k === "repo" ? "owner/name" : "login"}
                     onChange={(e) => setFilter(k, e.target.value.trim())} />
            </label>
          ))}
        </div>
        {queue.isError && <p className="error">Could not load the queue: {(queue.error as Error).message}</p>}
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>Pull request</th><th>Author</th><th>Size</th><th>Risk</th><th>AI findings</th><th>Reviewers</th><th>Waiting</th></tr>
            </thead>
            <tbody>
              {queue.data?.map((q) => (
                <tr key={q.id}>
                  <td>
                    <Link to={`/prs/${q.id}`} className="strong">{q.title}</Link>
                    <div className="mono muted">{q.repo} #{q.number}</div>
                  </td>
                  <td>{q.author}</td>
                  <td className="mono">+{q.additions} −{q.deletions}</td>
                  <td>
                    <span className={`pill risk-${q.riskBand.toLowerCase()}`}>{q.riskBand}</span>
                    {q.riskFactors.length > 0 && <div className="muted small">{q.riskFactors.join(" · ")}</div>}
                  </td>
                  <td>
                    {Object.entries(q.openFindingsByReviewer).map(([r, n]) => (
                      <span key={r} className="chip">{r}: {n}</span>
                    ))}
                    {Object.keys(q.openFindingsByReviewer).length === 0 && <span className="muted">none open</span>}
                  </td>
                  <td>{q.requestedReviewers.join(", ") || <span className="muted">none requested</span>}</td>
                  <td>{hours(q.hoursWaiting)}</td>
                </tr>
              ))}
              {queue.data?.length === 0 && (
                <tr><td colSpan={7} className="muted">No open PRs match. If this is a fresh install, check the Plugins page.</td></tr>
              )}
            </tbody>
          </table>
        </div>
      </section>

      {s && s.reviewers.length > 0 && (
        <section className="card">
          <h2>AI reviewers, last {s.windowDays} days</h2>
          <div className="table-wrap">
            <table>
              <thead><tr><th>Reviewer</th><th>Findings</th><th>Unknown severity</th><th>Open on open PRs</th><th>High/critical merged unresolved</th></tr></thead>
              <tbody>
                {s.reviewers.map((r) => (
                  <tr key={r.reviewerId}>
                    <td className="strong">{r.reviewerId}</td>
                    <td>{r.findings}</td>
                    <td>{r.findings ? `${Math.round((100 * r.unknownSeverity) / r.findings)}%` : "–"}</td>
                    <td>{r.open}</td>
                    <td>{r.mergedWhileOpenHigh}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}
    </>
  );
}

function Kpi({ label, value }: { label: string; value: string }) {
  return (
    <div className="card kpi">
      <div className="muted small">{label}</div>
      <div className="kpi-value">{value}</div>
    </div>
  );
}
