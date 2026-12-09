import { useQuery } from "@tanstack/react-query";
import { Link, useParams, useSearchParams } from "react-router-dom";
import { api, Outcome, OutcomeCounts, when } from "../api";
import { OUTCOME_LABEL, OUTCOME_MEANING, PAGES } from "../labels";
import { Empty, OutcomeBadge, PageIntro, Rate, SeverityBadge } from "../ui";

const OUTCOMES: Outcome[] = ["FIXED", "ESCAPED", "DISMISSED", "IGNORED", "ACKNOWLEDGED", "OPEN"];

export default function ReviewerDetailPage() {
  const { id = "" } = useParams();
  const [params, setParams] = useSearchParams();
  const days = Number(params.get("days") ?? 90);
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
      <Link to={`/reviewers?days=${days}`}>← {PAGES.bots.title}</Link>
      <PageIntro title={id} question={`Which of ${id}'s comments are worth reading, and which could be muted? (last ${days} days)`}>
        <p>The tables split the bot's comments by how serious it said they were, and by topic. Look for rows with a high
          "Acted on" share: that's where the bot is useful. Rows that are mostly rejected or ignored are candidates to switch off
          in the bot's own settings.</p>
      </PageIntro>

      <div className="two-col">
        <section className="card grow"><h2>By how serious the bot said it was</h2><Breakdown rows={bySeverity.data} severity /></section>
        <section className="card grow"><h2>By topic</h2><Breakdown rows={byCategory.data} /></section>
      </div>

      <section className="card">
        <h2>Real examples</h2>
        <p className="muted small">Pick an outcome to read actual comments. Reading a handful is the best way to trust (or doubt) the numbers.</p>
        <div className="actions wrap" role="group" aria-label="Filter by outcome">
          <button className={outcome === "" ? "selected" : ""} onClick={() => setOutcome("")}>All</button>
          {OUTCOMES.map((o) => (
            <button key={o} className={outcome === o ? "selected" : ""} title={OUTCOME_MEANING[o]} onClick={() => setOutcome(o)}>{OUTCOME_LABEL[o]}</button>
          ))}
        </div>
        <ul className="findings">
          {examples.data?.map((f) => (
            <li key={f.id}>
              <SeverityBadge severity={f.severity} />
              <OutcomeBadge outcome={f.outcome} />
              <span className="chip">{f.category}</span>
              <a href={f.url} target="_blank" rel="noreferrer">{f.summary}</a>
              <div className="muted small">
                <Link to={`/prs/${f.prId}`}>{f.repo} #{f.prNumber}</Link> · {f.prTitle} · {f.path ?? "whole PR"}{f.line ? ` line ${f.line}` : ""} · {when(f.outcomeAt)}
              </div>
            </li>
          ))}
        </ul>
        {examples.data?.length === 0 && <Empty title="No comments with this outcome" why="Try another outcome or a longer time window." />}
      </section>
    </>
  );
}

function Breakdown({ rows, severity }: { rows: OutcomeCounts[] | undefined; severity?: boolean }) {
  if (!rows) return <p className="muted">Loading…</p>;
  if (rows.length === 0) return <p className="muted">No comments.</p>;
  return (
    <div className="table-wrap">
      <table className="compact">
        <thead><tr><th></th><th>Comments</th><th>Acted on</th><th>Rejected</th><th>Ignored</th><th>Became bugs</th></tr></thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.key}>
              <td>{severity ? <SeverityBadge severity={r.key} /> : <span className="strong">{r.key}</span>}</td>
              <td>{r.total}</td>
              <td><Rate value={r.fixRate} n={r.fixed} of={r.closed} good /></td>
              <td><Rate value={r.noiseRate} n={r.dismissed} of={r.closed} /></td>
              <td><Rate value={r.ignoreRate} n={r.ignored} of={r.closed} /></td>
              <td>{r.escaped}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
