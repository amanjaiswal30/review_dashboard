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
}
