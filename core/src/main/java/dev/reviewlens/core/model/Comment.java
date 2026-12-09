package dev.reviewlens.core.model;

import java.time.Instant;

/**
 * One comment in a review thread. {@code authorIsBot} is set by the source when the host knows it.
 * {@code thumbsUp}/{@code thumbsDown} are reaction counts (0 when the host doesn't report them).
 */
public record Comment(String externalId, String author, boolean authorIsBot,
                      String body, String url, Instant createdAt, int thumbsUp, int thumbsDown) {

    /** Convenience constructor for hosts or tests without reaction data. */
    public Comment(String externalId, String author, boolean authorIsBot, String body, String url, Instant createdAt) {
        this(externalId, author, authorIsBot, body, url, createdAt, 0, 0);
    }
}
