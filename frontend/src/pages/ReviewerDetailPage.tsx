import { useQuery } from "@tanstack/react-query";
import { Link, useParams, useSearchParams } from "react-router-dom";
import { api, OUTCOME_HELP, Outcome, OutcomeCounts, when } from "../api";
import { Rate } from "./ReviewersPage";

const OUTCOMES: Outcome[] = ["FIXED", "ESCAPED", "DISMISSED", "IGNORED", "ACKNOWLEDGED", "OPEN"];

export default function ReviewerDetailPage() {
  const { id = "" } = useParams();
  const [params, setParams] = useSearchParams();
  const days = Number(params.get("days") ?? 30);
  const outcome = params.get("outcome") ?? "";

  const bySeverity = useQuery({ queryKey: ["bd", id, "severity", days], queryFn: () => api.breakdown(id, "severity", days) });
  const byCategory = useQuery({ queryKey: ["bd", id, "category", days], queryFn: () => api.breakdown(id, "category", days) });
  const examples = useQuery({ queryKey: ["ex", id, outcome, days], queryFn: () => api.examples(id, outcome, days) });

  const setOutcome = (o: string) => {
    const next = new URLSearchParams(params);
    if (o) next.set("outcome", o); else next.delete("outcome");
    setParams(next, { replace: true });
  };

  return (
    <>
      <Link to={`/reviewers?days=${days}`}>← AI reviewers</Link>
      <header className="page-head">
        <div>
          <h1>{id}</h1>
          <p className="muted">Last {days} days. Rates are over closed findings.</p>
        </div>
      </header>

      <div className="two-col">
        <section className="card grow"><h2>By severity</h2><Breakdown rows={bySeverity.data} /></section>
        <section className="card grow"><h2>By category</h2><Breakdown rows={byCategory.data} /></section>
      </div>

      <section className="card">
        <h2>Example findings</h2>
        <div className="actions wrap" role="group" aria-label="Filter by outcome">
          <button className={outcome === "" ? "selected" : ""} onClick={() => setOutcome("")}>All</button>
          {OUTCOMES.map((o) => (
            <button key={o} className={outcome === o ? "selected" : ""} title={OUTCOME_HELP[o]} onClick={() => setOutcome(o)}>{o}</button>
          ))}
        </div>
        <ul className="findings">
          {examples.data?.map((f) => (
            <li key={f.id}>
              <span className={`pill sev-${f.severity.toLowerCase()}`}>{f.severity}</span>
              <span className={`pill out-${f.outcome.toLowerCase()}`}>{f.outcome}</span>
              <span className="chip">{f.category}</span>
              <a href={f.url} target="_blank" rel="noreferrer">{f.summary}</a>
              <div className="muted small">
                <Link to={`/prs/${f.prId}`}>{f.repo} #{f.prNumber}</Link> · {f.prTitle} · {f.path ?? "(PR-level)"}{f.line ? `:${f.line}` : ""} · {when(f.outcomeAt)}
              </div>
            </li>
          ))}
          {examples.data?.length === 0 && <li className="muted">No findings with this outcome in the window.</li>}
        </ul>
      </section>
    </>
  );
}

function Breakdown({ rows }: { rows: OutcomeCounts[] | undefined }) {
  if (!rows) return <p className="muted">Loading…</p>;
  if (rows.length === 0) return <p className="muted">No findings.</p>;
  return (
    <div className="table-wrap">
      <table>
        <thead><tr><th></th><th>Findings</th><th>Fix</th><th>Noise</th><th>Ignore</th><th>Escaped</th><th>Open</th></tr></thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.key}>
              <td className="strong">{r.key}</td>
              <td>{r.total}</td>
              <td><Rate value={r.fixRate} n={r.fixed} of={r.closed} good /></td>
              <td><Rate value={r.noiseRate} n={r.dismissed} of={r.closed} /></td>
              <td><Rate value={r.ignoreRate} n={r.ignored} of={r.closed} /></td>
              <td>{r.escaped}</td>
              <td>{r.open}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
