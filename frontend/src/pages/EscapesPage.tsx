import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { api, when } from "../api";
import { OUTCOME_LABEL, PAGES } from "../labels";
import type { Outcome } from "../api";
import { Empty, PageIntro, SeverityBadge } from "../ui";

const WINDOWS = [30, 90, 180];

export default function EscapesPage() {
  const qc = useQueryClient();
  const [params, setParams] = useSearchParams();
  const days = Number(params.get("days") ?? 90);
  const escapes = useQuery({ queryKey: ["escapes", days], queryFn: () => api.escapes(days) });
  const run = useMutation({ mutationFn: api.runEscapes, onSuccess: () => setTimeout(() => qc.invalidateQueries({ queryKey: ["escapes"] }), 5000) });

  return (
    <>
      <PageIntro title={PAGES.escapes.title} question={PAGES.escapes.question}
        actions={<>
          {WINDOWS.map((d) => (
            <button key={d} className={d === days ? "selected" : ""} onClick={() => setParams({ days: String(d) })}>Last {d} days</button>
          ))}
          <button onClick={() => run.mutate()} disabled={run.isPending}>{run.isPending ? "Looking…" : "Look for new ones"}</button>
        </>}>
        <p>Each item is a three-step story: <strong>1.</strong> an AI bot warned about some code, <strong>2.</strong> the team
          ignored or rejected the warning, and <strong>3.</strong> later a bug-fix PR had to change that same file.</p>
        <p>Bug fixes are recognised by their title ("fix", "revert", "hotfix") or labels ("bug", "regression"), then traced
          back with git blame to the PR that wrote the code. Matching is by file, not exact line, so treat each item as a lead
          worth a look, not as proof.</p>
      </PageIntro>

      {escapes.isError && <p className="error">Could not load this list.</p>}
      {escapes.data?.length === 0 && (
        <section className="card">
          <Empty title="Nothing found in this time window"
            why="That's good news, or there isn't enough history yet: it needs merged bug-fix PRs that trace back to PRs where a bot commented."
            todo={<>Click <strong>Look for new ones</strong>, try a longer window, or fetch more history (see the README, "Getting real numbers").</>} />
        </section>
      )}

      <div className="story-list">
        {escapes.data?.map((e) => (
          <section key={`${e.findingId}-${e.fixNumber}`} className="card story">
            <ol className="steps">
              <li>
                <span className="step-label">Bot warned</span>
                <div><SeverityBadge severity={e.severity} /> <span className="chip">{e.reviewerId}</span>{" "}
                  <a href={e.findingUrl} target="_blank" rel="noreferrer">{e.summary}</a></div>
                <div className="muted small">on <Link to={`/prs/${e.introducingPrId}`}>{e.repo} #{e.introducingNumber}</Link> ({e.introducingTitle}) · {e.path}{e.line ? ` line ${e.line}` : ""}</div>
              </li>
              <li>
                <span className="step-label">Team response</span>
                <div>{e.outcomeBefore ? OUTCOME_LABEL[e.outcomeBefore as Outcome] ?? e.outcomeBefore.toLowerCase() : "Not acted on"}</div>
              </li>
              <li>
                <span className="step-label">Bug fixed later</span>
                <div><a href={e.fixUrl} target="_blank" rel="noreferrer">#{e.fixNumber} {e.fixTitle}</a></div>
                <div className="muted small">merged {when(e.fixMergedAt)} · recognised by its {e.fixReason.startsWith("label") ? e.fixReason.replace("label:", "label ") : "title"}</div>
              </li>
            </ol>
          </section>
        ))}
      </div>
    </>
  );
}
