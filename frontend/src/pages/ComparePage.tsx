import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router-dom";
import { api, money, OutcomeCounts } from "../api";
import { METRIC, PAGES } from "../labels";
import { Empty, PageIntro, Rate } from "../ui";

export default function ComparePage() {
  const [params, setParams] = useSearchParams();
  const days = Number(params.get("days") ?? 90);
  const reviewers = useQuery({ queryKey: ["scorecard", 365], queryFn: () => api.scorecard(365) });
  const ids = reviewers.data?.map((r) => r.reviewerId) ?? [];
  const a = params.get("a") ?? ids[0] ?? "";
  const b = params.get("b") ?? ids[1] ?? "";
  const cmp = useQuery({
    queryKey: ["compare", a, b, days],
    queryFn: () => api.compare(a, b, days),
    enabled: !!a && !!b && a !== b,
  });

  const set = (key: string, value: string) => {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value); else next.delete(key);
    setParams(next, { replace: true });
  };
  const c = cmp.data;

  return (
    <>
      <PageIntro title={PAGES.compare.title} question={PAGES.compare.question}>
        <p>To be fair, only pull requests where <strong>both</strong> bots commented are counted. Two comments count as "the same
          problem" when they're on the same file within 3 lines of each other.</p>
        <p>The most telling row is <strong>useful comments only this bot made</strong>: problems it caught that the other missed,
          and that people actually acted on. If that number is near zero, the bot adds little on top of the other.</p>
      </PageIntro>

      {reviewers.data && ids.length < 2 ? (
        <section className="card">
          <Empty title="You need two AI bots to compare"
            why={ids.length === 1 ? `Only ${ids[0]} is set up. That's normal: most teams run one bot.` : "No AI bots have commented yet."}
            todo={<>This page is for trials, when you run two bots side by side. To judge a single bot, use
              the <Link to="/reviewers">bot report card</Link> or <Link to="/replay">test it on past bugs</Link>.</>} />
        </section>
      ) : (
        <section className="card filters">
          <label><span>First bot</span>
            <select value={a} onChange={(e) => set("a", e.target.value)}>{ids.map((id) => <option key={id}>{id}</option>)}</select></label>
          <label><span>Second bot</span>
            <select value={b} onChange={(e) => set("b", e.target.value)}>{ids.map((id) => <option key={id}>{id}</option>)}</select></label>
          <label><span>Time window</span>
            <select value={days} onChange={(e) => set("days", e.target.value)}>
              {[30, 90, 180].map((d) => <option key={d} value={d}>Last {d} days</option>)}
            </select></label>
        </section>
      )}

      {a && b && a === b && ids.length >= 2 && <p className="error">Pick two different bots.</p>}
      {cmp.isError && <p className="error">Could not load the comparison.</p>}

      {c && (
        <section className="card">
          <h2>{c.sharedPrs} pull request{c.sharedPrs === 1 ? "" : "s"} where both commented (last {c.days} days)</h2>
          <div className="table-wrap">
            <table>
              <thead><tr><th></th><th>{c.a}</th><th>{c.b}</th></tr></thead>
              <tbody>
                <Row label="Comments on these PRs" a={c.countsA.total} b={c.countsB.total} />
                <RateRow label={METRIC.actedOn.label} a={c.countsA} b={c.countsB} pick={(x) => [x.fixRate, x.fixed, x.closed]} />
                <RateRow label={METRIC.rejected.label} a={c.countsA} b={c.countsB} pick={(x) => [x.noiseRate, x.dismissed, x.closed]} />
                <RateRow label={METRIC.ignored.label} a={c.countsA} b={c.countsB} pick={(x) => [x.ignoreRate, x.ignored, x.closed]} />
                <Row label="Became bugs" a={c.countsA.escaped} b={c.countsB.escaped} />
                <Row label="Same problem raised by both" a={c.overlapA} b={c.overlapB} />
                <Row label="Raised only by this bot" a={c.onlyA} b={c.onlyB} />
                <Row label="…and useful (fixed, or became a bug)" a={c.usefulOnlyA} b={c.usefulOnlyB} strong />
                <Row label={`${METRIC.costPerUseful.label} (all PRs)`}
                     a={money(c.scoreA?.costPerUsefulFinding, c.scoreA?.currency)}
                     b={money(c.scoreB?.costPerUsefulFinding, c.scoreB?.currency)} />
              </tbody>
            </table>
          </div>
        </section>
      )}
    </>
  );
}

function Row({ label, a, b, strong }: { label: string; a: number | string; b: number | string; strong?: boolean }) {
  return <tr><td className={strong ? "strong" : ""}>{label}</td><td className={strong ? "strong" : ""}>{a}</td><td className={strong ? "strong" : ""}>{b}</td></tr>;
}

function RateRow({ label, a, b, pick }: { label: string; a: OutcomeCounts; b: OutcomeCounts; pick: (x: OutcomeCounts) => [number | null, number, number] }) {
  const [va, na, oa] = pick(a);
  const [vb, nb, ob] = pick(b);
  return <tr><td>{label}</td><td><Rate value={va} n={na} of={oa} /></td><td><Rate value={vb} n={nb} of={ob} /></td></tr>;
}
