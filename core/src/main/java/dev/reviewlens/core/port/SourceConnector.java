package dev.reviewlens.core.port;

import dev.reviewlens.core.escape.FixRules;
import dev.reviewlens.core.model.FixTrace;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** Plug point for code hosts (GitHub, GitLab, Bitbucket, ...). */
public interface SourceConnector extends Plugin {

    Set<Capability> capabilities();

    /** Repositories this source is configured to read. */
    List<RepoRef> repositories();

    /**
     * Pull requests in {@code repo} updated strictly after {@code since}, newest first.
     * The connector handles paging and stops once it reaches {@code since}; callers must close the stream.
     */
    Stream<PullRequestSnapshot> changedSince(RepoRef repo, Instant since);

    /**
     * Bug-fix PRs merged after {@code since}, each traced to the PRs that last touched the lines it
     * changed. Only called when {@link Capability#FIX_HISTORY} is declared.
     */
    default List<FixTrace> traceFixes(RepoRef repo, Instant since, FixRules rules) {
        return List.of();
    }

    /**
     * One PR's title, description and per-file diff, for replaying it through a reviewer. Sources that
     * can't provide it return {@code null}.
     */
    default ReplayInput replayInput(RepoRef repo, int number) {
        return null;
    }

    /**
     * Specific PRs by number (missing numbers are skipped). The default scans all history, which is fine for
     * small sources; real code hosts should fetch the numbers directly.
     */
    default List<PullRequestSnapshot> pullRequests(RepoRef repo, java.util.Collection<Integer> numbers) {
        java.util.Set<Integer> wanted = new java.util.HashSet<>(numbers);
        try (Stream<PullRequestSnapshot> all = changedSince(repo, Instant.EPOCH)) {
            return all.filter(p -> wanted.contains(p.number())).toList();
        }
    }
}
