package dev.reviewlens.core.model;

import java.time.Instant;
import java.util.List;

/**
 * A merged bug-fix PR (revert, hotfix, bug-labelled...) traced back to the PRs that introduced the
 * lines it changed. {@code reason} says why it was considered a fix, e.g. "title" or "label:bug".
 */
public record FixTrace(RepoRef repo, int number, String url, String title, Instant mergedAt, String reason,
                       List<IntroducedChange> introduced) {
    public FixTrace {
        introduced = introduced == null ? List.of() : List.copyOf(introduced);
    }

    /** {@code lines} = how many of the fix's changed lines were last touched by PR {@code prNumber} in {@code path}. */
    public record IntroducedChange(int prNumber, String path, int lines) {}
}
