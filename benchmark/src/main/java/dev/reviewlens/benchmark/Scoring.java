package dev.reviewlens.benchmark;

import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.FixTrace;
import dev.reviewlens.core.outcome.Outcome;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Pure scoring rules, shared by recorded bots and replayed reviewers. No I/O. */
final class Scoring {

    private Scoring() {}

    /** A past PR that later bug fixes traced back to, and the files those fixes had to change. */
    record Case(String repo, int pr, Set<String> buggyFiles, List<Integer> fixes) {}

    /** How one reviewer did on one case. {@code caught}: buggy file → what it said there. */
    record CaseResult(String reviewer, String mode, String repo, int pr, boolean reviewed, int findings, int onBuggyFiles,
                      Map<String, String> caught, int caughtButNotActedOn, Set<String> buggyFiles, String error) {}

    /** Aggregate over cases the reviewer actually reviewed (or ran on). Rates in percent, null when empty. */
    record Score(String reviewer, String mode, int prs, int prsCaught, int files, int filesCaught, long findings, long onBuggy,
                 int caughtButNotActedOn, int failed, Double fileRecall, Double prRecall, Double findingsPerPr, Double onTarget) {}

    static List<Case> cases(String repo, List<FixTrace> traces) {
        Map<Integer, Case> out = new TreeMap<>(Comparator.reverseOrder());
        for (FixTrace t : traces) {
            for (FixTrace.IntroducedChange c : t.introduced()) {
                if (c.prNumber() == t.number()) {
                    continue; // a fix can't be its own cause
                }
                Case k = out.computeIfAbsent(c.prNumber(), n -> new Case(repo, n, new LinkedHashSet<>(), new ArrayList<>()));
                k.buggyFiles().add(c.path());
                if (!k.fixes().contains(t.number())) {
                    k.fixes().add(t.number());
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    /**
     * @param outcomes outcome per finding (by external id) when known (recorded bots); empty for replays
     */
    static CaseResult score(String reviewer, String mode, Case c, List<Finding> findings, Map<String, Outcome> outcomes) {
        Map<String, String> caught = new LinkedHashMap<>();
        int onBuggy = 0;
        int notActedOn = 0;
        for (Finding f : findings) {
            if (f.path() == null) {
                continue;
            }
            String p = normalise(f.path());
            if (c.buggyFiles().contains(p)) {
                onBuggy++;
                if (!caught.containsKey(p)) {
                    caught.put(p, (f.line() == null ? "" : "line " + f.line() + ": ") + f.summary());
                    Outcome o = outcomes.get(f.externalId());
                    if (o == Outcome.IGNORED || o == Outcome.DISMISSED || o == Outcome.ACKNOWLEDGED) {
                        notActedOn++;
                    }
                }
            }
        }
        return new CaseResult(reviewer, mode, c.repo(), c.pr(), !findings.isEmpty() || "replay".equals(mode), findings.size(),
                onBuggy, caught, notActedOn, c.buggyFiles(), null);
    }

    static Score aggregate(String reviewer, String mode, List<CaseResult> results) {
        int prs = 0, prsCaught = 0, files = 0, filesCaught = 0, notActed = 0, failed = 0;
        long findings = 0, onBuggy = 0;
        for (CaseResult r : results) {
            if (r.error() != null) {
                failed++;
                continue;
            }
            if (!r.reviewed()) {
                continue; // recorded bot didn't look at this PR: not its miss
            }
            prs++;
            files += r.buggyFiles().size();
            filesCaught += r.caught().size();
            prsCaught += r.caught().isEmpty() ? 0 : 1;
            findings += r.findings();
            onBuggy += r.onBuggyFiles();
            notActed += r.caughtButNotActedOn();
        }
        return new Score(reviewer, mode, prs, prsCaught, files, filesCaught, findings, onBuggy, notActed, failed,
                pct(filesCaught, files), pct(prsCaught, prs), prs == 0 ? null : Math.round(10.0 * findings / prs) / 10.0, pct(onBuggy, findings));
    }

    static String normalise(String path) {
        String p = path.trim().replace('\\', '/');
        if (p.startsWith("./")) {
            return p.substring(2);
        }
        if (p.startsWith("a/") || p.startsWith("b/")) {
            return p.substring(2);
        }
        return p;
    }

    private static Double pct(long part, long whole) {
        return whole == 0 ? null : Math.round(1000.0 * part / whole) / 10.0;
    }
}
