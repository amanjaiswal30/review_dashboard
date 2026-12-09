package dev.reviewlens.core.model;

import java.util.List;

/**
 * An inline review thread anchored to a file and line (path/line may be null for PR-level threads).
 * {@code outdated} is true when the code the thread points at changed in a later commit
 * (GitHub computes this as {@code isOutdated}). {@code comments} holds the opening comment and replies, oldest first.
 */
public record ReviewThread(String externalId, String path, Integer line,
                           boolean resolved, boolean outdated, List<Comment> comments) {
    public ReviewThread {
        comments = comments == null ? List.of() : List.copyOf(comments);
    }

    /** Convenience constructor for hosts or tests without outdated information. */
    public ReviewThread(String externalId, String path, Integer line, boolean resolved, List<Comment> comments) {
        this(externalId, path, line, resolved, false, comments);
    }

    public Comment firstComment() {
        return comments.isEmpty() ? null : comments.get(0);
    }

    /** Replies after the opening comment. */
    public List<Comment> replies() {
        return comments.size() <= 1 ? List.of() : comments.subList(1, comments.size());
    }
}
