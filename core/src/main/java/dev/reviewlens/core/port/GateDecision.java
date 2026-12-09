package dev.reviewlens.core.port;

import dev.reviewlens.core.model.RepoRef;

/**
 * What a gate should report for one PR head commit.
 *
 * @param state       SUCCESS or FAILURE (PENDING while undecided)
 * @param description short human text, e.g. "2 open high-severity findings from trusted AI reviewers"
 * @param targetUrl   link back to the dashboard (may be null)
 */
public record GateDecision(RepoRef repo, int prNumber, String headSha, State state, String description, String targetUrl) {

    public enum State { SUCCESS, FAILURE, PENDING }
}
