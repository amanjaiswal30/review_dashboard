package dev.reviewlens.app.eval;

import dev.reviewlens.app.plugin.PluginRegistry;
import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.port.ReplayInput;
import dev.reviewlens.core.port.ReplayableReviewer;
import dev.reviewlens.core.port.SourceConnector;
import dev.reviewlens.core.util.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Replay evaluation. Eval cases come from escape detection: PRs that a later bug fix traced back to, and the
 * files that fix had to change. Each case PR's original diff is fed to a {@link ReplayableReviewer}; it
 * "catches" a case file if it raises any finding on that file. The reviewer never sees the fix.
 * Runs are sequential on one background thread, so a slow local model can't overload the machine.
 */
@Service
public class EvalService {

    private static final Logger log = LoggerFactory.getLogger(EvalService.class);
    public static final int MAX_PRS_LIMIT = 200;

    private final PluginRegistry registry;
    private final EvalStore store;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "replay-eval");
        t.setDaemon(true);
        return t;
    });

    public EvalService(PluginRegistry registry, EvalStore store) {
        this.registry = registry;
        this.store = store;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void failInterruptedRuns() {
        int n = store.failInterrupted();
        if (n > 0) {
            log.info("marked {} replay run(s) interrupted by the last shutdown as failed", n);
        }
    }

    public List<EvalStore.EvalCase> cases(int maxPrs) {
        return store.cases(Math.min(maxPrs, MAX_PRS_LIMIT));
    }

    /** Queues a run and returns its id; the run proceeds in the background. */
    public long start(String reviewerId, int maxPrs) {
        ReplayableReviewer reviewer = registry.replayers().stream().filter(r -> r.id().equals(reviewerId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("no replayer with id '" + reviewerId + "'; configured: "
                        + registry.replayers().stream().map(ReplayableReviewer::id).toList()));
        int limit = Math.max(1, Math.min(maxPrs, MAX_PRS_LIMIT));
        long runId = store.startRun(reviewerId, limit);
        worker.submit(() -> execute(runId, reviewer, limit));
        return runId;
    }

    void execute(long runId, ReplayableReviewer reviewer, int limit) {
        try {
            List<EvalStore.EvalCase> cases = store.cases(limit);
            for (EvalStore.EvalCase c : cases) {
                evaluate(runId, reviewer, c);
            }
            store.finishRun(runId, "DONE", cases.isEmpty() ? "no eval cases yet: run escape detection first" : null);
            log.info("replay run {} of {} finished over {} PR(s)", runId, reviewer.id(), cases.size());
        } catch (RuntimeException e) {
            store.finishRun(runId, "FAILED", e.getMessage());
            log.warn("replay run {} failed", runId, e);
        }
    }

    void evaluate(long runId, ReplayableReviewer reviewer, EvalStore.EvalCase c) {
        Optional<SourceConnector> source = registry.sources().stream().filter(s -> s.id().equals(c.sourceId())).findFirst();
        if (source.isEmpty()) {
            store.savePr(runId, c, 0, 0, "source '" + c.sourceId() + "' is no longer configured", Map.of());
            return;
        }
        try {
            ReplayInput input = source.get().replayInput(new RepoRef(c.sourceId(), c.repo()), c.prNumber());
            if (input == null) {
                store.savePr(runId, c, 0, 0, "source '" + c.sourceId() + "' can't provide PR diffs", Map.of());
                return;
            }
            List<Finding> findings = reviewer.replay(input);
            Map<String, String> caught = score(c, findings);
            int onBuggy = (int) findings.stream().filter(f -> f.path() != null && c.buggyPaths().contains(normalise(f.path()))).count();
            store.savePr(runId, c, findings.size(), onBuggy, null, caught);
        } catch (RuntimeException e) {
            store.savePr(runId, c, 0, 0, Text.summary(String.valueOf(e.getMessage()), 500), Map.of());
        }
    }

    /** buggy path -> summary of the first finding on it. */
    static Map<String, String> score(EvalStore.EvalCase c, List<Finding> findings) {
        Map<String, String> caught = new LinkedHashMap<>();
        for (Finding f : findings) {
            if (f.path() == null) {
                continue;
            }
            String p = normalise(f.path());
            if (c.buggyPaths().contains(p)) {
                caught.putIfAbsent(p, (f.line() == null ? "" : "line " + f.line() + ": ") + f.summary());
            }
        }
        return caught;
    }

    /** Reviewers sometimes answer "./src/a.c", "a/src/a.c" or "b/src/a.c" (diff prefixes). */
    static String normalise(String path) {
        String p = path.trim().replace('\\', '/');
        if (p.startsWith("./")) {
            p = p.substring(2);
        } else if (p.startsWith("a/") || p.startsWith("b/")) {
            p = p.substring(2);
        }
        return p;
    }
}
