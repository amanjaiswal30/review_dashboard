import { useQuery } from "@tanstack/react-query";
import { useSearchParams } from "react-router-dom";
import { api, money, OutcomeCounts } from "../api";
import { Rate } from "./ReviewersPage";

export default function ComparePage() {
  const [params, setParams] = useSearchParams();
  const days = Number(params.get("days") ?? 30);
  const a = params.get("a") ?? "";
  const b = params.get("b") ?? "";
  const reviewers = useQuery({ queryKey: ["scorecard", 365], queryFn: () => api.scorecard(365) });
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
  const ids = reviewers.data?.map((r) => r.reviewerId) ?? [];
  const c = cmp.data;

  return (
    <>
      <header className="page-head">
        <div>
          <h1>Compare AI reviewers</h1>
          <p className="muted">Only PRs where both reviewers left findings are counted, so neither gets credit for code the other never saw.
            Findings overlap when they are on the same PR and file within 3 lines.</p>
        </div>
      </header>

      <section className="card filters">
        <label><span>Reviewer A</span>
          <select value={a} onChange={(e) => set("a", e.target.value)}>
            <option value="">choose…</option>{ids.map((id) => <option key={id}>{id}</option>)}
          </select></label>
        <label><span>Reviewer B</span>
          <select value={b} onChange={(e) => set("b", e.target.value)}>
            <option value="">choose…</option>{ids.map((id) => <option key={id}>{id}</option>)}
          </select></label>
        <label><span>Window</span>
          <select value={days} onChange={(e) => set("days", e.target.value)}>
            {[30, 90, 180].map((d) => <option key={d} value={d}>{d} days</option>)}
          </select></label>
      </section>

      {ids.length < 2 && <p className="muted">Comparison needs at least two AI reviewers with findings. Add another entry under <code>reviewers</code> in the config.</p>}
      {a && b && a === b && <p className="error">Pick two different reviewers.</p>}
      {cmp.isError && <p className="error">Could not load the comparison.</p>}

      {c && (
        <>
          <section className="card">
            <h2>{c.sharedPrs} PR{c.sharedPrs === 1 ? "" : "s"} reviewed by both in the last {c.days} days</h2>
            <div className="table-wrap">
              <table>
                <thead><tr><th></th><th>{c.a}</th><th>{c.b}</th></tr></thead>
                <tbody>
                  <Row label="Findings on shared PRs" a={c.countsA.total} b={c.countsB.total} />
                  <RateRow label="Fix rate" a={c.countsA} b={c.countsB} pick={(x) => [x.fixRate, x.fixed, x.closed]} />
                  <RateRow label="Noise rate" a={c.countsA} b={c.countsB} pick={(x) => [x.noiseRate, x.dismissed, x.closed]} />
                  <RateRow label="Ignore rate" a={c.countsA} b={c.countsB} pick={(x) => [x.ignoreRate, x.ignored, x.closed]} />
                  <Row label="Escaped" a={c.countsA.escaped} b={c.countsB.escaped} />
                  <Row label="Also found by the other" a={c.overlapA} b={c.overlapB} />
                  <Row label="Found only by this reviewer" a={c.onlyA} b={c.onlyB} />
                  <Row label="…of which useful (fixed or escaped)" a={c.usefulOnlyA} b={c.usefulOnlyB} strong />
                  <Row label={`Cost per useful finding (all PRs, ${c.days}d)`}
                       a={money(c.scoreA?.costPerUsefulFinding, c.scoreA?.currency)}
                       b={money(c.scoreB?.costPerUsefulFinding, c.scoreB?.currency)} />
                </tbody>
              </table>
            </div>
            <p className="muted small">"Useful only" is the clearest signal of unique value: problems this reviewer caught that the other missed and that people acted on.</p>
          </section>
        </>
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
