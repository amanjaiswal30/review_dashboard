package dev.reviewlens.core.model;

import java.time.Instant;
import java.util.List;

/**
 * Everything the core needs to know about one pull/merge request, as read from a code host.
 * Built by SourceConnector plugins; consumed by the store and by ReviewerAdapter plugins.
 */
public record PullRequestSnapshot(
        RepoRef repo,
        String externalId,
        int number,
        String title,
        String url,
        String author,
        PrState state,
        boolean draft,
        Instant createdAt,
        Instant readyAt,
        Instant updatedAt,
        Instant mergedAt,
        Instant closedAt,
        int additions,
        int deletions,
        int changedFiles,
        CiState ci,
        List<ReviewerStatus> reviewers,
        List<ReviewThread> threads,
        List<Annotation> annotations,
        String headSha) {

    /** Constructor for sources or tests that don't know the head commit. */
    public PullRequestSnapshot(RepoRef repo, String externalId, int number, String title, String url, String author,
                               PrState state, boolean draft, Instant createdAt, Instant readyAt, Instant updatedAt,
                               Instant mergedAt, Instant closedAt, int additions, int deletions, int changedFiles,
                               CiState ci, List<ReviewerStatus> reviewers, List<ReviewThread> threads,
                               List<Annotation> annotations) {
        this(repo, externalId, number, title, url, author, state, draft, createdAt, readyAt, updatedAt, mergedAt,
                closedAt, additions, deletions, changedFiles, ci, reviewers, threads, annotations, null);
    }

    public PullRequestSnapshot {
        reviewers = reviewers == null ? List.of() : List.copyOf(reviewers);
        threads = threads == null ? List.of() : List.copyOf(threads);
        annotations = annotations == null ? List.of() : List.copyOf(annotations);
        ci = ci == null ? CiState.NONE : ci;
    }

    /** Earliest response from a human reviewer other than the author, or null. */
    public Instant firstReviewAt() {
        return reviewers.stream()
                .filter(r -> r.respondedAt() != null && !r.login().equalsIgnoreCase(author))
                .map(ReviewerStatus::respondedAt)
                .min(Instant::compareTo)
                .orElse(null);
    }
}
