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
  availableTypes: { sources: string[]; reviewers: string[]; notifiers: string[] };
}
export interface SourceStatus { sourceId: string; lastStartedAt: string | null; lastFinishedAt: string | null; prsSynced: number; findingsSeen: number; lastError: string | null; }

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
