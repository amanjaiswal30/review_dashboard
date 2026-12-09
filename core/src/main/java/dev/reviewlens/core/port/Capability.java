package dev.reviewlens.core.port;

/**
 * Optional abilities a source may have. The core checks these and degrades gracefully
 * instead of assuming every host supports everything.
 */
public enum Capability {
    /** Review threads can be marked resolved on this host. */
    RESOLVABLE_THREADS,
    /** The source reports check-run style annotations on commits. */
    CHECK_ANNOTATIONS,
    /** The source can return changed lines between two commits (used by outcome tracking). */
    COMMIT_DIFFS,
    /** The source can receive push events instead of being polled. */
    WEBHOOKS,
    /** The source can trace merged bug-fix PRs back to the PRs that introduced the changed lines. */
    FIX_HISTORY
}
