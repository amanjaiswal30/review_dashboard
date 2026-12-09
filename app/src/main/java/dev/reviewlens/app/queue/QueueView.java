package dev.reviewlens.app.queue;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Read models returned by the API. */
public final class QueueView {

    private QueueView() {}

    public record QueueItem(long id, String source, String repo, int number, String title, String url,
                            String author, int additions, int deletions, String ciState,
                            Instant readyAt, Instant firstReviewAt, double hoursWaiting,
                            double riskWeight, double priority, String riskBand, List<String> riskFactors,
                            List<String> requestedReviewers, Map<String, Long> openFindingsByReviewer) {}

    public record FindingView(long id, String reviewerId, String severity, String category, String summary,
                              String path, Integer line, String url, boolean resolved, Instant createdAt,
                              String outcome) {}

    public record ReviewerView(String login, boolean requested, String state, Instant respondedAt) {}

    public record PrDetail(long id, String source, String repo, int number, String title, String url, String author,
                           String state, boolean draft, int additions, int deletions, int changedFiles,
                           String ciState, Instant createdAt, Instant readyAt, Instant firstReviewAt,
                           Instant mergedAt, List<ReviewerView> reviewers, List<FindingView> findings) {}

    public record ReviewerStats(String reviewerId, long findings, long unknownSeverity, long open,
                                long mergedWhileOpenHigh) {}

    public record Summary(long openPrs, Double medianHoursToFirstReview, long mergedWithOpenHigh,
                          int windowDays, List<ReviewerStats> reviewers) {}
}
