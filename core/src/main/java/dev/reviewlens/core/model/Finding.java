package dev.reviewlens.core.model;

import java.time.Instant;
import java.util.Objects;

/**
 * One issue raised by an AI reviewer, normalised. {@code reviewerId} is the id from the
 * reviewers section of the config, never a hard-coded vendor name.
 */
public record Finding(String reviewerId, String externalId, String threadId,
                      String path, Integer line, Severity severity, String category,
                      String summary, String url, boolean resolved, Instant createdAt) {
    public Finding {
        Objects.requireNonNull(reviewerId, "reviewerId");
        Objects.requireNonNull(externalId, "externalId");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(summary, "summary");
        category = category == null ? "other" : category;
    }
}
