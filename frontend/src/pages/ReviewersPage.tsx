import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { api, money, OUTCOME_HELP, Outcome, pct } from "../api";

const WINDOWS = [7, 30, 90];

export default function ReviewersPage() {
  const [params, setParams] = useSearchParams();
  const days = Number(params.get("days") ?? 30);
  const scores = useQuery({ queryKey: ["scorecard", days], queryFn: () => api.scorecard(days) });

  return (
    <>
      <header className="page-head">
        <div>
          <h1>AI reviewers</h1>
          <p className="muted">What happened to each reviewer's findings. Rates are over closed findings
            (fixed + dismissed + acknowledged + ignored + escaped); escape rate is over findings people did not act on.
            The count is shown with every rate.</p>
        </div>
        <div className="actions" role="group" aria-label="Time window">
          {WINDOWS.map((d) => (
            <button key={d} className={d === days ? "selected" : ""} onClick={() => setParams({ days: String(d) })}>{d} days</button>
          ))}
        </div>
      </header>

      <section className="card">
        {scores.isError && <p className="error">Could not load the scorecard.</p>}
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Reviewer</th><th>Findings</th><th>Fix rate</th><th>Noise rate</th><th>Ignore rate</th>
                <th>Escape rate</th><th>Acknowledged</th><th>Still open</th><th>Per 100 changed lines</th><th>PRs</th><th>Cost per useful finding</th>
              </tr>
            </thead>
            <tbody>
              {scores.data?.map((s) => {
                const c = s.counts;
                return (
                  <tr key={s.reviewerId}>
                    <td><Link className="strong" to={`/reviewers/${encodeURIComponent(s.reviewerId)}?days=${days}`}>{s.reviewerId}</Link>
                      {c.lowSample && <div className="muted small">few closed findings yet</div>}</td>
                    <td>{c.total}</td>
                    <td><Rate value={c.fixRate} n={c.fixed} of={c.closed} good /></td>
                    <td><Rate value={c.noiseRate} n={c.dismissed} of={c.closed} /></td>
                    <td><Rate value={c.ignoreRate} n={c.ignored} of={c.closed} /></td>
                    <td><Rate value={c.escapeRate} n={c.escaped} of={c.ignored + c.dismissed + c.acknowledged + c.escaped} /></td>
                    <td><Rate value={c.acknowledgedRate} n={c.acknowledged} of={c.closed} /></td>
                    <td>{c.open}</td>
                    <td>{s.findingsPer100Lines ?? "–"}</td>
                    <td>{s.prs}</td>
                    <td>{s.costPerUsefulFinding != null ? money(s.costPerUsefulFinding, s.currency)
                      : s.costInWindow != null ? <span className="muted small">no useful findings yet</span>
                      : <span className="muted small">set cost in config</span>}</td>
                  </tr>
                );
              })}
              {scores.data?.length === 0 && <tr><td colSpan={11} className="muted">No findings in this window yet.</td></tr>}
            </tbody>
          </table>
        </div>
      </section>

      <section className="card">
        <h2>How outcomes are decided</h2>
        <ul className="plain small">
          {(Object.keys(OUTCOME_HELP) as Outcome[]).map((o) => (
            <li key={o}><span className={`pill out-${o.toLowerCase()}`}>{o}</span> {OUTCOME_HELP[o]}</li>
          ))}
        </ul>
      </section>
    </>
  );
}

export function Rate({ value, n, of, good }: { value: number | null; n: number; of: number; good?: boolean }) {
  return (
    <span>
      <span className={good && value != null && value >= 50 ? "strong" : ""}>{pct(value)}</span>
      {of > 0 && <span className="muted small"> ({n}/{of})</span>}
    </span>
  );
}
