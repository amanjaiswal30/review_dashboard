package dev.reviewlens.core.port;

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
}
