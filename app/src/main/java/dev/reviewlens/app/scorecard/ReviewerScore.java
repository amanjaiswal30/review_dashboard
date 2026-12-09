package dev.reviewlens.app.scorecard;

/**
 * One AI reviewer's scorecard over a time window.
 * {@code findingsPer100Lines} normalises volume by the size of the PRs the reviewer commented on.
 */
public record ReviewerScore(String reviewerId, OutcomeCounts counts, long prs, long changedLines,
                            Double findingsPer100Lines) {

    public static ReviewerScore of(String reviewerId, OutcomeCounts counts, long prs, long changedLines) {
        Double per100 = changedLines == 0 ? null : Math.round(10000.0 * counts.total() / changedLines) / 100.0;
        return new ReviewerScore(reviewerId, counts, prs, changedLines, per100);
    }
}
