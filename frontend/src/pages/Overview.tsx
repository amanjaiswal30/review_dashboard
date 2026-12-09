import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { api, hours } from "../api";
import { PAGES } from "../labels";
import { Empty, PageIntro } from "../ui";

const FILTERS = [
  { key: "repo", label: "Repository", placeholder: "owner/name" },
  { key: "author", label: "Author", placeholder: "GitHub login" },
  { key: "reviewer", label: "Reviewer", placeholder: "GitHub login" },
] as const;

const RISK_LABEL: Record<string, string> = { HIGH: "Look soon", MEDIUM: "Some risk", LOW: "Routine" };

export default function Overview() {
  const [params, setParams] = useSearchParams();
  const filters = Object.fromEntries(FILTERS.map((f) => [f.key, params.get(f.key) ?? ""]));
  const summary = useQuery({ queryKey: ["summary"], queryFn: api.summary });
  const queue = useQuery({ queryKey: ["queue", filters], queryFn: () => api.queue(filters) });

  const setFilter = (key: string, value: string) => {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value); else next.delete(key);
    setParams(next, { replace: true });
  };

  const s = summary.data;
  const filtered = Object.values(filters).some(Boolean);
  return (
    <>
      <PageIntro title={PAGES.queue.title} question={PAGES.queue.question}>
        <p>Open pull requests, most urgent first. Urgency = how long it has waited × how risky it looks. A PR looks riskier when
          an AI bot flagged serious problems that are still unanswered, when the change is large, or when its tests are failing.
          The reasons are listed under each label.</p>
      </PageIntro>

      <section className="kpis" aria-label="Key numbers">
        <Kpi label="Open pull requests" value={s ? String(s.openPrs) : "…"} />
        <Kpi label="Typical wait for a first human review" value={s ? hours(s.medianHoursToFirstReview) : "…"}
             hint={s ? `median, last ${s.windowDays} days` : undefined} />
        <Kpi label="Merged with a serious AI warning unanswered" value={s ? String(s.mergedWithOpenHigh) : "…"}
             hint={s ? `last ${s.windowDays} days` : undefined} />
        <Kpi label="AI bots commenting" value={s ? String(s.reviewers.length) : "…"}
             hint={s && s.reviewers.length > 0 ? "see the bot report card" : undefined} link={s && s.reviewers.length > 0 ? "/reviewers" : undefined} />
      </section>

      <section className="card">
        <div className="filters">
          {FILTERS.map((f) => (
            <label key={f.key}>
              <span>{f.label}</span>
              <input value={filters[f.key]} placeholder={f.placeholder} onChange={(e) => setFilter(f.key, e.target.value.trim())} />
            </label>
          ))}
        </div>
        {queue.isError && <p className="error">Could not load the list: {(queue.error as Error).message}</p>}
        {queue.data && queue.data.length > 0 && (
          <div className="table-wrap">
            <table>
              <thead>
                <tr><th>Pull request</th><th>Urgency</th><th>Waiting</th><th>Unanswered AI comments</th><th>Size</th><th>Reviewers asked</th></tr>
              </thead>
              <tbody>
                {queue.data.map((q) => (
                  <tr key={q.id}>
                    <td>
                      <Link to={`/prs/${q.id}`} className="strong">{q.title}</Link>
                      <div className="muted small">{q.repo} #{q.number} · by {q.author}</div>
                    </td>
                    <td>
                      <span className={`pill risk-${q.riskBand.toLowerCase()}`}>{RISK_LABEL[q.riskBand] ?? q.riskBand}</span>
                      {q.riskFactors.length > 0 && <div className="muted small">{q.riskFactors.join(" · ")}</div>}
                    </td>
                    <td className="strong">{hours(q.hoursWaiting)}</td>
                    <td>
                      {Object.entries(q.openFindingsByReviewer).map(([r, n]) => (
                        <span key={r} className="chip">{r}: {n}</span>
                      ))}
                      {Object.keys(q.openFindingsByReviewer).length === 0 && <span className="muted">none</span>}
                    </td>
                    <td className="mono small">+{q.additions} −{q.deletions}</td>
                    <td>{q.requestedReviewers.join(", ") || <span className="muted">nobody yet</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {queue.data?.length === 0 && (filtered
          ? <Empty title="No open PRs match these filters" why="Clear a filter to see more." />
          : <Empty title="No open pull requests" why="Either everything is reviewed, or nothing has been fetched yet."
                   todo={<>On a fresh install, go to <Link to="/plugins">Setup & health</Link> and click <strong>Fetch latest PRs</strong>.</>} />)}
      </section>
    </>
  );
}

function Kpi({ label, value, hint, link }: { label: string; value: string; hint?: string; link?: string }) {
  return (
    <div className="card kpi">
      <div className="muted small">{label}</div>
      <div className="kpi-value">{value}</div>
      {hint && (link ? <Link className="small" to={link}>{hint} →</Link> : <div className="muted small">{hint}</div>)}
    </div>
  );
}
