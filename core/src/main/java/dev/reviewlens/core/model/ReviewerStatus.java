package dev.reviewlens.core.model;

import java.time.Instant;

/**
 * A human reviewer on a PR. {@code requested} is true while a review request is pending.
 * {@code state} is the latest review state (APPROVED, CHANGES_REQUESTED, COMMENTED) or null.
 */
public record ReviewerStatus(String login, boolean requested, String state, Instant respondedAt) {}
