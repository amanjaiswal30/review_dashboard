package dev.reviewlens.core.port;

import dev.reviewlens.core.model.Finding;

import java.util.List;

/**
 * An AI reviewer that can be run on demand against a past PR, for replay evaluation. Unlike
 * {@link ReviewerAdapter} (which reads comments a bot already left), this one actually invokes a reviewer:
 * a CLI, a script around an LLM API, a local model... Implementations must not post anything anywhere.
 */
public interface ReplayableReviewer extends Plugin {

    /** Findings the reviewer raises on this PR. {@code path} must be repo-relative, like the diff. */
    List<Finding> replay(ReplayInput input);
}
