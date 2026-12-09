// Every user-facing word for the product's concepts lives here, so pages stay consistent and jargon-free.
// API field names are unchanged; only what people read changes.

import type { Outcome } from "./api";

export const PAGES = {
  queue: { title: "PRs waiting for review", nav: "PRs to review", question: "Which pull requests should someone look at first?" },
  bots: { title: "AI bot report card", nav: "Bot report card", question: "Are our AI code-review bots worth listening to?" },
  compare: { title: "Compare two bots", nav: "Compare bots", question: "If we run two AI bots, which one adds more?" },
  escapes: { title: "Warnings that became bugs", nav: "Warnings → bugs", question: "When we ignored a bot, did it come back to bite us?" },
  replay: { title: "Test bots on past bugs", nav: "Test on past bugs", question: "Would a bot have warned us about bugs we already had?" },
  setup: { title: "Setup & health", nav: "Setup & health", question: "Is everything connected and working?" },
} as const;

export const OUTCOME_LABEL: Record<Outcome, string> = {
  OPEN: "Waiting",
  FIXED: "Fixed",
  DISMISSED: "Rejected",
  ACKNOWLEDGED: "Noted, not fixed",
  IGNORED: "Ignored",
  ABANDONED: "PR closed",
  ESCAPED: "Became a bug",
};

export const OUTCOME_MEANING: Record<Outcome, string> = {
  OPEN: "The PR is still open and nobody has acted on the comment yet. Not counted in the scores yet.",
  FIXED: "The code the bot pointed at was changed afterwards. The comment was useful.",
  DISMISSED: "Someone replied that it's wrong or not needed (\"false positive\", \"won't fix\"…) or gave it a 👎.",
  ACKNOWLEDGED: "Someone marked the comment as resolved but didn't change the code.",
  IGNORED: "The PR was merged and nobody responded to the comment.",
  ABANDONED: "The PR was closed without merging. Not counted in the scores.",
  ESCAPED: "It was ignored or rejected, and later a bug fix changed that same file. The bot was probably right.",
};

/** Order used in legends and bars: good → neutral → bad. */
export const OUTCOME_ORDER: Outcome[] = ["FIXED", "ACKNOWLEDGED", "DISMISSED", "IGNORED", "ESCAPED", "OPEN", "ABANDONED"];

export const METRIC = {
  actedOn: { label: "Acted on", help: "Of the comments whose PR is finished, the share that led to a code change. Higher is better." },
  rejected: { label: "Rejected", help: "Share people said was wrong or not needed. High means the bot is noisy." },
  ignored: { label: "Ignored", help: "Share nobody responded to before the PR merged." },
  becameBugs: { label: "Became bugs", help: "Of the comments people didn't act on, the share where a later bug fix changed that file." },
  notedOnly: { label: "Noted only", help: "Share marked resolved without a code change." },
  per100: { label: "Comments per 100 lines", help: "How chatty the bot is, adjusted for PR size." },
  costPerUseful: { label: "Cost per useful comment", help: "What you pay for the bot ÷ comments that were acted on or became bugs." },
} as const;

export const TOO_EARLY = "Too early to judge: fewer than 10 of its comments are on finished PRs.";

export const PLUGIN_KIND: Record<string, string> = {
  SourceConnector: "Code host",
  ReviewerAdapter: "AI bot",
  ReplayableReviewer: "Bot for testing",
  Notifier: "Message channel",
  Gate: "Merge check",
};

export function severityLabel(s: string): string {
  const v = s.toUpperCase();
  return v === "UNKNOWN" ? "No severity" : v.charAt(0) + v.slice(1).toLowerCase();
}

export type Verdict = { label: string; tone: "good" | "bad" | "mixed" | "neutral"; why: string };

/**
 * A quick plain-language read of a bot's numbers. Deliberately simple and explained, so nobody mistakes it for magic.
 */
export function verdict(fixRate: number | null, noiseRate: number | null, lowSample: boolean): Verdict {
  if (lowSample || fixRate == null) {
    return { label: "Too early to judge", tone: "neutral", why: TOO_EARLY };
  }
  if (fixRate >= 40 && (noiseRate ?? 0) < 20) {
    return { label: "Worth listening to", tone: "good", why: `${fixRate}% of its comments led to a fix, and few were rejected.` };
  }
  if (fixRate < 15 || (noiseRate ?? 0) >= 30) {
    return { label: "Mostly noise", tone: "bad", why: `Only ${fixRate}% led to a fix and ${noiseRate ?? 0}% were rejected as wrong or unnecessary.` };
  }
  return { label: "Mixed", tone: "mixed", why: `${fixRate}% led to a fix. Look at which kinds of comments work and mute the rest.` };
}
