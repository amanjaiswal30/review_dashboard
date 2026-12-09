import type { ReactNode } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { api, money, ReviewerScore } from "../api";
import { METRIC, PAGES, verdict } from "../labels";
import { Empty, OutcomeBar, OutcomeLegend, PageIntro, Rate } from "../ui";

export { Rate } from "../ui";

const WINDOWS = [30, 90, 180];

export default function ReviewersPage() {
  const [params, setParams] = useSearchParams();
  const days = Number(params.get("days") ?? 90);
  const scores = useQuery({ queryKey: ["scorecard", days], queryFn: () => api.scorecard(days) });

  return (
    <>
      <PageIntro title={PAGES.bots.title} question={PAGES.bots.question}
        actions={WINDOWS.map((d) => (
          <button key={d} className={d === days ? "selected" : ""} onClick={() => setParams({ days: String(d) })}>Last {d} days</button>
        ))}>
        <p>Every comment an AI bot leaves on a pull request is tracked until the PR is finished. Then we look at what people
          did with it. A good bot's comments lead to code changes; a noisy bot's get rejected or ignored.</p>
        <p>Scores only count comments on <strong>finished</strong> PRs (merged, or where someone already responded), so a new setup
          shows "not enough data" for a while. The colours in each bar mean:</p>
        <OutcomeLegend />
      </PageIntro>

      {scores.isError && <p className="error">Could not load the report card.</p>}
      {scores.data?.length === 0 && (
        <section className="card">
          <Empty title="No AI comments in this time window"
            why="Either no bot has commented on synced PRs yet, or the bot's login doesn't match the config."
            todo={<>Check <Link to="/plugins">Setup & health</Link>, or choose a longer time window.</>} />
        </section>
      )}

      <div className="bot-grid">
        {scores.data?.map((s) => <BotCard key={s.reviewerId} s={s} days={days} />)}
      </div>
    </>
  );
}

function BotCard({ s, days }: { s: ReviewerScore; days: number }) {
  const c = s.counts;
  const v = verdict(c.fixRate, c.noiseRate, c.lowSample);
  const notActedOn = c.ignored + c.dismissed + c.acknowledged + c.escaped;
  return (
    <section className="card bot-card">
      <div className="row-between">
        <h2><Link to={`/reviewers/${encodeURIComponent(s.reviewerId)}?days=${days}`}>{s.reviewerId}</Link></h2>
        <span className={`verdict verdict-${v.tone}`}>{v.label}</span>
      </div>
      <p className="muted small">{v.why}</p>
      <p className="small">{c.total} comments on {s.prs} PRs · {c.open} still waiting</p>
      <OutcomeBar counts={c} />
      <dl className="metrics">
        <Metric m={METRIC.actedOn}><Rate value={c.fixRate} n={c.fixed} of={c.closed} good /></Metric>
        <Metric m={METRIC.rejected}><Rate value={c.noiseRate} n={c.dismissed} of={c.closed} /></Metric>
        <Metric m={METRIC.ignored}><Rate value={c.ignoreRate} n={c.ignored} of={c.closed} /></Metric>
        <Metric m={METRIC.becameBugs}><Rate value={c.escapeRate} n={c.escaped} of={notActedOn} /></Metric>
        <Metric m={METRIC.per100}>{s.findingsPer100Lines ?? <span className="muted small">not enough data</span>}</Metric>
        <Metric m={METRIC.costPerUseful}>
          {s.costPerUsefulFinding != null ? money(s.costPerUsefulFinding, s.currency)
            : s.costInWindow != null ? <span className="muted small">no useful comments yet</span>
            : <span className="muted small">add the bot's price in the config</span>}
        </Metric>
      </dl>
      <Link className="small" to={`/reviewers/${encodeURIComponent(s.reviewerId)}?days=${days}`}>See which kinds of comments work →</Link>
    </section>
  );
}

function Metric({ m, children }: { m: { label: string; help: string }; children: ReactNode }) {
  return (
    <div title={m.help}>
      <dt>{m.label}</dt>
      <dd>{children}</dd>
    </div>
  );
}
