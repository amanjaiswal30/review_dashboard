// Small shared building blocks so every page explains itself the same way.

import { ReactNode } from "react";
import type { Outcome, OutcomeCounts } from "./api";
import { OUTCOME_LABEL, OUTCOME_MEANING, OUTCOME_ORDER, severityLabel } from "./labels";

export function PageIntro({ title, question, children, actions }: {
  title: string; question: string; children?: ReactNode; actions?: ReactNode;
}) {
  return (
    <header className="page-head">
      <div className="page-intro">
        <h1>{title}</h1>
        <p className="question">{question}</p>
        {children && (
          <details className="howto">
            <summary>How to read this page</summary>
            <div className="howto-body">{children}</div>
          </details>
        )}
      </div>
      {actions && <div className="actions">{actions}</div>}
    </header>
  );
}

export function Empty({ title, why, todo }: { title: string; why: ReactNode; todo?: ReactNode }) {
  return (
    <div className="empty">
      <p className="empty-title">{title}</p>
      <p className="muted">{why}</p>
      {todo && <p className="empty-todo">{todo}</p>}
    </div>
  );
}

export function OutcomeBadge({ outcome }: { outcome: Outcome }) {
  return (
    <span className={`pill out-${outcome.toLowerCase()}`} title={OUTCOME_MEANING[outcome]}>
      {OUTCOME_LABEL[outcome]}
    </span>
  );
}

export function SeverityBadge({ severity }: { severity: string }) {
  return <span className={`pill sev-${severity.toLowerCase()}`}>{severityLabel(severity)}</span>;
}

/** A percentage with its count, or a plain "not enough data" instead of a bare dash. */
export function Rate({ value, n, of, good }: { value: number | null; n: number; of: number; good?: boolean }) {
  if (value == null) {
    return <span className="muted small" title="No finished PRs with comments from this bot yet">not enough data</span>;
  }
  return (
    <span>
      <span className={good && value >= 40 ? "strong good-ink" : ""}>{value}%</span>
      {of > 0 && <span className="muted small"> ({n} of {of})</span>}
    </span>
  );
}

const COUNT_KEY: Record<Outcome, keyof OutcomeCounts> = {
  OPEN: "open", FIXED: "fixed", DISMISSED: "dismissed", ACKNOWLEDGED: "acknowledged",
  IGNORED: "ignored", ABANDONED: "abandoned", ESCAPED: "escaped",
};

/** One horizontal bar: what happened to every comment, by outcome. */
export function OutcomeBar({ counts }: { counts: OutcomeCounts }) {
  const parts = OUTCOME_ORDER.map((o) => ({ o, n: Number(counts[COUNT_KEY[o]] ?? 0) })).filter((p) => p.n > 0);
  const total = parts.reduce((a, p) => a + p.n, 0);
  if (total === 0) return null;
  return (
    <div>
      <div className="bar" role="img"
           aria-label={parts.map((p) => `${OUTCOME_LABEL[p.o]} ${p.n}`).join(", ")}>
        {parts.map((p) => (
          <span key={p.o} className={`bar-part out-${p.o.toLowerCase()}`} style={{ flexGrow: p.n }}
                title={`${OUTCOME_LABEL[p.o]}: ${p.n} (${Math.round((100 * p.n) / total)}%)`} />
        ))}
      </div>
      <div className="bar-legend small">
        {parts.map((p) => (
          <span key={p.o}><i className={`dot out-${p.o.toLowerCase()}`} />{OUTCOME_LABEL[p.o]} {p.n}</span>
        ))}
      </div>
    </div>
  );
}

export function OutcomeLegend() {
  return (
    <ul className="plain small legend">
      {OUTCOME_ORDER.map((o) => (
        <li key={o}><OutcomeBadge outcome={o} /> {OUTCOME_MEANING[o]}</li>
      ))}
    </ul>
  );
}
