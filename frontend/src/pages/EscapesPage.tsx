import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { api, when } from "../api";

const WINDOWS = [30, 90, 180];

export default function EscapesPage() {
  const qc = useQueryClient();
  const [params, setParams] = useSearchParams();
  const days = Number(params.get("days") ?? 90);
  const escapes = useQuery({ queryKey: ["escapes", days], queryFn: () => api.escapes(days) });
  const run = useMutation({ mutationFn: api.runEscapes, onSuccess: () => setTimeout(() => qc.invalidateQueries({ queryKey: ["escapes"] }), 5000) });

  return (
    <>
      <header className="page-head">
        <div>
          <h1>Escapes</h1>
          <p className="muted">AI findings people ignored or dismissed, on code that a later bug-fix PR changed.
            Matched by PR and file (from git blame of the fix), so treat each one as a lead to check, not proof.</p>
        </div>
        <div className="actions">
          {WINDOWS.map((d) => (
            <button key={d} className={d === days ? "selected" : ""} onClick={() => setParams({ days: String(d) })}>{d} days</button>
          ))}
          <button onClick={() => run.mutate()} disabled={run.isPending}>Run detection now</button>
        </div>
      </header>

      <section className="card">
        {escapes.isError && <p className="error">Could not load escapes.</p>}
        <ul className="findings">
          {escapes.data?.map((e) => (
            <li key={`${e.findingId}-${e.fixNumber}`}>
              <span className={`pill sev-${e.severity.toLowerCase()}`}>{e.severity}</span>
              <span className="pill out-escaped">ESCAPED</span>
              <span className="chip">{e.reviewerId}</span>
              <a href={e.findingUrl} target="_blank" rel="noreferrer">{e.summary}</a>
              <div className="small">
                <span className="muted">Was {e.outcomeBefore?.toLowerCase() ?? "not acted on"} on </span>
                <Link to={`/prs/${e.introducingPrId}`}>{e.repo} #{e.introducingNumber}</Link>
                <span className="muted"> ({e.introducingTitle}) · {e.path}{e.line ? `:${e.line}` : ""}</span>
              </div>
              <div className="small">
                <span className="muted">Later fixed by </span>
                <a href={e.fixUrl} target="_blank" rel="noreferrer">#{e.fixNumber} {e.fixTitle}</a>
                <span className="muted"> · merged {when(e.fixMergedAt)} · matched by {e.fixReason}</span>
              </div>
            </li>
          ))}
          {escapes.data?.length === 0 && (
            <li className="muted">No escapes in this window. Detection runs every few hours; fixes are recognised by title
              (revert / fix / hotfix) or labels (bug, hotfix, regression), configurable under <code>escapes</code>.</li>
          )}
        </ul>
      </section>
    </>
  );
}
