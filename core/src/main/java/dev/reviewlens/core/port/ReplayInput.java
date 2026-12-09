package dev.reviewlens.core.port;

import dev.reviewlens.core.model.RepoRef;

import java.util.List;

/** A past PR as a reviewer would have seen it: title, description and the per-file diff. */
public record ReplayInput(RepoRef repo, int number, String title, String body, List<FileDiff> files) {

    public ReplayInput {
        files = files == null ? List.of() : List.copyOf(files);
        body = body == null ? "" : body;
    }

    /** {@code patch} is the unified diff hunk text for one file, as code hosts return it (may be empty for binaries). */
    public record FileDiff(String path, String status, String patch) {}
}
