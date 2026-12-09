package dev.reviewlens.benchmark;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Markdown leaderboard and CSV of every case, ready to publish or to paste into a post. */
final class Report {

    private Report() {}

    static String leaderboard(List<Scoring.Score> scores, Map<String, Integer> casesPerRepo, int minPrs) {
        StringBuilder b = new StringBuilder();
        int total = casesPerRepo.values().stream().mapToInt(Integer::intValue).sum();
        b.append("# AI code reviewer benchmark: would it have warned about real past bugs?\n\n");
        b.append("Generated ").append(LocalDate.now()).append(" from ").append(total).append(" past pull requests in ")
                .append(casesPerRepo.size()).append(" public repositories that later needed a bug fix.\n\n");
        b.append("| Reviewer | How it was measured | Bug files spotted | PRs with a hit | PRs scored | Comments per PR | Comments on a bug file | Spotted but not acted on |\n");
        b.append("| --- | --- | --- | --- | --- | --- | --- | --- |\n");
        scores.stream()
                .sorted(Comparator.comparing((Scoring.Score s) -> s.fileRecall() == null ? -1 : s.fileRecall()).reversed())
                .forEach(s -> b.append("| ").append(s.reviewer())
                        .append(" | ").append("recorded".equals(s.mode()) ? "what it said at the time" : "replayed on the original diff")
                        .append(" | ").append(pct(s.fileRecall())).append(" (").append(s.filesCaught()).append("/").append(s.files()).append(")")
                        .append(" | ").append(pct(s.prRecall()))
                        .append(" | ").append(s.prs()).append(s.prs() < minPrs ? " ⚠ few" : "").append(s.failed() > 0 ? " (" + s.failed() + " failed)" : "")
                        .append(" | ").append(s.findingsPerPr() == null ? "–" : s.findingsPerPr())
                        .append(" | ").append(pct(s.onTarget()))
                        .append(" | ").append("recorded".equals(s.mode()) ? String.valueOf(s.caughtButNotActedOn()) : "–")
                        .append(" |\n"));
        b.append("\n## Cases per repository\n\n| Repository | Past PRs that later needed a fix |\n| --- | --- |\n");
        casesPerRepo.forEach((r, n) -> b.append("| ").append(r).append(" | ").append(n).append(" |\n"));
        b.append("""

                ## Method

                1. **Bug fixes.** Merged PRs whose title starts with fix / revert / hotfix / bugfix, or that carry a bug label.
                2. **Where the bug came from.** For each fix, the lines it changed are traced with `git blame` (on the commit before
                   the fix) to the earlier PR that last wrote them. That PR and those files are one test case.
                3. **Recorded reviewers** (bots installed on the repo) are scored on the comments they actually left on that earlier PR,
                   and only on PRs where they commented at all, so a bot isn't penalised for PRs from before it was installed.
                4. **Replayed reviewers** are given the earlier PR's title, description and diff (never the fix) and their comments
                   are scored the same way.
                5. A buggy file counts as **spotted** if the reviewer commented anywhere on that file.

                ## Read with care

                - Matching is by file, not exact line: a reviewer can flag the right file for the wrong reason.
                - Blame finds who last touched a line, not who introduced the bug, so some cases are noise.
                - "Bug files spotted" rewards commenting on everything; read it together with comments per PR and comments on a bug file.
                - These repos are public, so AI models may have seen the later fixes during training. That flatters replayed models.
                - Reviewers with few scored PRs (⚠) are not comparable yet.
                """);
        return b.toString();
    }

    static String casesCsv(List<Scoring.CaseResult> results) {
        StringBuilder b = new StringBuilder("reviewer,mode,repo,pr,reviewed,buggy_files,spotted_files,comments,comments_on_bug_files,spotted_not_acted_on,error\n");
        for (Scoring.CaseResult r : results) {
            b.append(csv(r.reviewer())).append(',').append(r.mode()).append(',').append(csv(r.repo())).append(',').append(r.pr()).append(',')
                    .append(r.reviewed()).append(',').append(csv(String.join(" ", r.buggyFiles()))).append(',')
                    .append(csv(String.join(" ", r.caught().keySet()))).append(',').append(r.findings()).append(',')
                    .append(r.onBuggyFiles()).append(',').append(r.caughtButNotActedOn()).append(',')
                    .append(csv(r.error() == null ? "" : r.error())).append('\n');
        }
        return b.toString();
    }

    private static String pct(Double v) {
        return v == null ? "–" : v + "%";
    }

    private static String csv(String s) {
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}
