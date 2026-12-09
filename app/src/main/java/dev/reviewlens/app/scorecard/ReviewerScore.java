package dev.reviewlens.app.scorecard;

/**
 * One AI reviewer's scorecard over a time window.
 * {@code findingsPer100Lines} normalises volume by the size of the PRs the reviewer commented on.
 * Cost fields are null unless {@code cost.monthly} is set for the reviewer; "useful" = fixed + escaped.
 */
public record ReviewerScore(String reviewerId, OutcomeCounts counts, long prs, long changedLines,
                            Double findingsPer100Lines, Double costInWindow, String currency,
                            Double costPerUsefulFinding) {

    public static ReviewerScore of(String reviewerId, OutcomeCounts counts, long prs, long changedLines) {
        return of(reviewerId, counts, prs, changedLines, null, 0);
    }

    public static ReviewerScore of(String reviewerId, OutcomeCounts counts, long prs, long changedLines,
                                   ReviewerCost cost, int days) {
        Double per100 = changedLines == 0 ? null : Math.round(10000.0 * counts.total() / changedLines) / 100.0;
        if (cost == null) {
            return new ReviewerScore(reviewerId, counts, prs, changedLines, per100, null, null, null);
        }
        long useful = counts.fixed() + counts.escaped();
        return new ReviewerScore(reviewerId, counts, prs, changedLines, per100, cost.forDays(days), cost.currency(),
                cost.perUseful(days, useful));
    }
}
