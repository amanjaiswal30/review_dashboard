// Typed client for the Spring Boot API. Shapes mirror app/.../queue/QueueView.java.

export interface QueueItem {
  id: number; source: string; repo: string; number: number; title: string; url: string; author: string;
  additions: number; deletions: number; ciState: string; readyAt: string | null; firstReviewAt: string | null;
  hoursWaiting: number; riskWeight: number; priority: number; riskBand: "LOW" | "MEDIUM" | "HIGH";
  riskFactors: string[]; requestedReviewers: string[]; openFindingsByReviewer: Record<string, number>;
}

export interface FindingView {
  id: number; reviewerId: string; severity: string; category: string; summary: string;
  path: string | null; line: number | null; url: string; resolved: boolean; createdAt: string | null;
  outcome: Outcome;
}

export type Outcome = "OPEN" | "FIXED" | "DISMISSED" | "ACKNOWLEDGED" | "IGNORED" | "ABANDONED" | "ESCAPED";

export interface OutcomeCounts {
  key: string; total: number; open: number; fixed: number; dismissed: number; acknowledged: number;
  ignored: number; abandoned: number; escaped: number; closed: number;
  fixRate: number | null; noiseRate: number | null; ignoreRate: number | null; acknowledgedRate: number | null;
  escapeRate: number | null;
  lowSample: boolean;
}
export interface ReviewerScore {
  reviewerId: string; counts: OutcomeCounts; prs: number; changedLines: number; findingsPer100Lines: number | null;
  costInWindow: number | null; currency: string | null; costPerUsefulFinding: number | null;
}
export interface Comparison {
  a: string; b: string; days: number; sharedPrs: number; countsA: OutcomeCounts; countsB: OutcomeCounts;
  overlapA: number; overlapB: number; onlyA: number; onlyB: number; usefulOnlyA: number; usefulOnlyB: number;
  scoreA: ReviewerScore | null; scoreB: ReviewerScore | null;
}
export interface EscapeRow {
  findingId: number; reviewerId: string; severity: string; category: string; summary: string; findingUrl: string;
  path: string | null; line: number | null; outcomeBefore: string | null;
  introducingPrId: number; introducingNumber: number; introducingTitle: string; repo: string;
  fixNumber: number; fixTitle: string; fixUrl: string; fixReason: string; fixMergedAt: string | null;
}

export interface ExampleFinding {
  id: number; reviewerId: string; outcome: Outcome; severity: string; category: string; summary: string;
  path: string | null; line: number | null; url: string; outcomeAt: string | null;
  prId: number; repo: string; prNumber: number; prTitle: string;
}

export interface ReviewerView { login: string; requested: boolean; state: string | null; respondedAt: string | null; }

export interface PrDetail {
  id: number; source: string; repo: string; number: number; title: string; url: string; author: string;
  state: string; draft: boolean; additions: number; deletions: number; changedFiles: number; ciState: string;
  createdAt: string; readyAt: string | null; firstReviewAt: string | null; mergedAt: string | null;
  reviewers: ReviewerView[]; findings: FindingView[];
}

export interface ReviewerStats { reviewerId: string; findings: number; unknownSeverity: number; open: number; mergedWhileOpenHigh: number; }
export interface Summary { openPrs: number; medianHoursToFirstReview: number | null; mergedWithOpenHigh: number; windowDays: number; reviewers: ReviewerStats[]; }

export interface CheckResult {
  port: string; id: string; type: string; checkedAt: string | null;
  report: { status: "OK" | "WARN" | "FAIL"; summary: string; details: Record<string, unknown> };
}
export interface PluginsResponse {
  configured: CheckResult[];
  availableTypes: { sources: string[]; reviewers: string[]; notifiers: string[]; gates?: string[] };
}
export interface SourceStatus { sourceId: string; lastStartedAt: string | null; lastFinishedAt: string | null; prsSynced: number; findingsSeen: number; lastError: string | null; }

export interface GateDecisionRow {
  gateId: string; prId: number; headSha: string | null; state: "SUCCESS" | "FAILURE" | "PENDING";
  description: string; decidedAt: string | null; published: boolean; error: string | null;
}
export interface GatePolicy { gateId: string; repos: string[]; severities: string[]; minFixRate: number; dryRun: boolean; dashboardUrl: string | null; }
export interface DigestItem { repo: string; number: number; title: string; url: string; detail: string; }
export interface Digest {
  generatedAt: string; slaHours: number; waiting: DigestItem[]; mergedWithFindings: DigestItem[]; escapes: DigestItem[];
  scorecard: string[]; subject: string; text: string; link: string | null;
}
export interface DigestPreview { digest: Digest; settings: { enabled: boolean; cron: string; slaHours: number; notifiers: string[] }; }

export interface RunScore {
  runId: number; reviewerId: string; mode: "replay" | "recorded"; status: string; startedAt: string | null; finishedAt: string | null;
  prs: number; prsFailed: number; files: number; filesCaught: number; prsCaught: number; findings: number; onBuggyFiles: number;
  fileRecall: number | null; prRecall: number | null; findingsPerPr: number | null; onTargetShare: number | null; error: string | null;
}
export interface EvalOverview { replayers: string[]; caseCount: number; recorded: RunScore[]; runs: RunScore[]; }
export interface CaseResult { repo: string; prNumber: number; path: string; caught: boolean; finding: string | null; }

async function get<T>(path: string): Promise<T> {
  const res = await fetch(path, { headers: { Accept: "application/json" } });
  if (!res.ok) throw new Error(`${res.status} ${res.statusText} for ${path}`);
  return res.json() as Promise<T>;
}

async function post<T>(path: string): Promise<T> {
  const res = await fetch(path, { method: "POST" });
  if (!res.ok) throw new Error(`${res.status} ${res.statusText} for ${path}`);
  return res.json() as Promise<T>;
}

export const api = {
  queue: (filters: Record<string, string>) => {
    const qs = new URLSearchParams(Object.entries(filters).filter(([, v]) => v)).toString();
    return get<QueueItem[]>(`/api/queue${qs ? `?${qs}` : ""}`);
  },
  pr: (id: string) => get<PrDetail>(`/api/prs/${id}`),
  summary: () => get<Summary>("/api/summary"),
  plugins: () => get<PluginsResponse>("/api/plugins"),
  recheck: () => post<CheckResult[]>("/api/plugins/check"),
  syncStatus: () => get<SourceStatus[]>("/api/sync/status"),
  syncNow: () => post<{ status: string }>("/api/sync"),
  compare: (a: string, b: string, days: number) =>
    get<Comparison>(`/api/reviewers/compare?a=${encodeURIComponent(a)}&b=${encodeURIComponent(b)}&days=${days}`),
  escapes: (days: number) => get<EscapeRow[]>(`/api/escapes?days=${days}`),
  runEscapes: () => post<{ status: string }>("/api/escapes/run"),
  gates: () => get<Record<string, GatePolicy>>("/api/gates"),
  prGates: (id: string) => get<GateDecisionRow[]>(`/api/prs/${id}/gates`),
  digestPreview: () => get<DigestPreview>("/api/digest/preview"),
  sendDigest: () => post<Record<string, string>>("/api/digest/send"),
  evalOverview: () => get<EvalOverview>("/api/eval"),
  evalRun: (id: number) => get<{ score: RunScore; results: CaseResult[] }>(`/api/eval/runs/${id}`),
  startEval: (reviewer: string, maxPrs: number) =>
    post<{ runId: number }>(`/api/eval/runs?reviewer=${encodeURIComponent(reviewer)}&maxPrs=${maxPrs}`),
  scorecard: (days: number) => get<ReviewerScore[]>(`/api/reviewers?days=${days}`),
  breakdown: (id: string, by: "severity" | "category", days: number) =>
    get<OutcomeCounts[]>(`/api/reviewers/${encodeURIComponent(id)}/breakdown?by=${by}&days=${days}`),
  examples: (id: string, outcome: string, days: number) =>
    get<ExampleFinding[]>(`/api/reviewers/${encodeURIComponent(id)}/findings?days=${days}&limit=50${outcome ? `&outcome=${outcome}` : ""}`),
};

export function hours(h: number | null | undefined): string {
  if (h == null) return "–";
  if (h < 1) return `${Math.round(h * 60)}m`;
  if (h < 48) return `${h.toFixed(1)}h`;
  return `${(h / 24).toFixed(1)}d`;
}

export function when(iso: string | null | undefined): string {
  return iso ? new Date(iso).toLocaleString() : "–";
}

export function pct(v: number | null | undefined): string {
  return v == null ? "–" : `${v}%`;
}

export const OUTCOME_HELP: Record<Outcome, string> = {
  OPEN: "Still open on an open PR",
  FIXED: "The flagged code changed after the comment",
  DISMISSED: "A human rejected it (disagreeing reply or 👎)",
  ACKNOWLEDGED: "Resolved without a code change",
  IGNORED: "PR merged with the finding untouched",
  ABANDONED: "PR closed without merging (not counted)",
  ESCAPED: "Ignored or dismissed, then a later bug fix changed that code: the reviewer was probably right",
};

export function money(v: number | null | undefined, currency: string | null | undefined): string {
  return v == null ? "–" : `${currency ?? ""} ${v.toLocaleString(undefined, { maximumFractionDigits: 2 })}`.trim();
}
