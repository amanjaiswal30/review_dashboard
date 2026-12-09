package dev.reviewlens.core.model;

import java.time.Instant;

/** One comment in a review thread. {@code authorIsBot} is set by the source when the host knows it. */
public record Comment(String externalId, String author, boolean authorIsBot,
                      String body, String url, Instant createdAt) {}
