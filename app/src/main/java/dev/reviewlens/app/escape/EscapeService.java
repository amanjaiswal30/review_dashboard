package dev.reviewlens.app.escape;

import dev.reviewlens.app.config.ReviewLensConfig;
import dev.reviewlens.app.plugin.PluginRegistry;
import dev.reviewlens.app.store.ReviewStore;
import dev.reviewlens.core.model.FixTrace;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.port.Capability;
import dev.reviewlens.core.port.SourceConnector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Periodically traces merged bug-fix PRs back to the PRs that introduced the lines they changed, then
 * marks AI findings that people ignored or dismissed on those PRs and files as ESCAPED.
 */
@Service
public class EscapeService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(EscapeService.class);

    private final PluginRegistry registry;
    private final ReviewStore reviewStore;
    private final EscapeStore store;
    private final TransactionTemplate tx;
    private final ReviewLensConfig config;
    private final ReentrantLock running = new ReentrantLock();
    private volatile RunResult last;

    public record RunResult(Instant startedAt, Instant finishedAt, int fixPrs, int newEscapes, String error) {}

    public EscapeService(PluginRegistry registry, ReviewStore reviewStore, EscapeStore store,
                         TransactionTemplate tx, ReviewLensConfig config) {
        this.registry = registry;
        this.reviewStore = reviewStore;
        this.store = store;
        this.tx = tx;
        this.config = config;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (config.escapes().enabled()) {
            // First run shortly after start-up, so the first sync has stored some PRs.
            registrar.addFixedDelayTask(this::runSafely, config.escapes().interval());
        }
    }

    void runSafely() {
        try {
            run();
        } catch (RuntimeException e) {
            log.warn("escape detection failed: {}", e.getMessage());
        }
    }

    public RunResult run() {
        if (!running.tryLock()) {
            return last;
        }
        Instant started = Instant.now();
        int fixes = 0;
        int escapes = 0;
        String error = null;
        try {
            Instant since = Instant.now().minus(Duration.ofDays(config.escapes().rules().lookbackDays()));
            for (SourceConnector source : registry.sources()) {
                if (!source.capabilities().contains(Capability.FIX_HISTORY)) {
                    continue;
                }
                for (RepoRef repo : source.repositories()) {
                    try {
                        List<FixTrace> traces = source.traceFixes(repo, since, config.escapes().rules());
                        long repoId = reviewStore.repoId(repo);
                        Integer changed = tx.execute(s -> {
                            traces.forEach(t -> store.saveTrace(repoId, t));
                            return store.markEscapes(repoId);
                        });
                        fixes += traces.size();
                        escapes += changed == null ? 0 : changed;
                    } catch (RuntimeException e) {
                        error = repo.fullName() + ": " + e.getMessage();
                        log.warn("escape tracing for {} failed: {}", repo.fullName(), e.getMessage());
                    }
                }
            }
            log.info("escape detection: traced {} fix PR(s), {} new escape(s)", fixes, escapes);
        } finally {
            last = new RunResult(started, Instant.now(), fixes, escapes, error);
            running.unlock();
        }
        return last;
    }

    public RunResult lastRun() {
        return last;
    }
}
