package dev.reviewlens.core.model;

import java.util.List;

/** An inline review thread anchored to a file and line (path/line may be null for PR-level threads). */
public record ReviewThread(String externalId, String path, Integer line,
                           boolean resolved, List<Comment> comments) {
    public ReviewThread {
        comments = comments == null ? List.of() : List.copyOf(comments);
    }

    public Comment firstComment() {
        return comments.isEmpty() ? null : comments.get(0);
    }
}
