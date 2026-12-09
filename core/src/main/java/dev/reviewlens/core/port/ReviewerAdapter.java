package dev.reviewlens.core.port;

import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.PullRequestSnapshot;

import java.util.List;

/**
 * Plug point for AI review tools. An adapter is a pure function over a PR snapshot: every tool's
 * output already arrives in the snapshot as comments or annotations, so adapters do no I/O.
 * Every returned finding must carry this adapter's {@link #id()}.
 */
public interface ReviewerAdapter extends Plugin {

    List<Finding> extract(PullRequestSnapshot pr);
}
