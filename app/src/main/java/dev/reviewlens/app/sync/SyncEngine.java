package dev.reviewlens.app.sync;

import dev.reviewlens.app.config.ReviewLensConfig;
import dev.reviewlens.app.escape.EscapeStore;
import dev.reviewlens.app.gate.GateService;
import dev.reviewlens.app.plugin.PluginRegistry;
import dev.reviewlens.app.store.ReviewStore;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.outcome.OutcomeClassifier;
import dev.reviewlens.core.port.ReviewerAdapter;
import dev.reviewlens.core.port.SourceConnector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.CacheManager;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

/**
 * Host-agnostic sync: for every configured source and repo, pull PRs changed since the cursor,
 * store them, and run every configured reviewer adapter over each snapshot. Knows nothing about
 * GraphQL, REST or any vendor; that all lives in plugins.
 */
@Service
public class SyncEngine implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(SyncEngine.class);

    private final PluginRegistry registry;
    private final ReviewStore store;
    private final TransactionTemplate tx;
    private final CacheManager caches;
    private final ReviewLensConfig config;
    private final OutcomeClassifier classifier;
    private final EscapeStore escapes;
    private final GateService gates;
    private final Map<String, SourceStatus> status = new ConcurrentHashMap<>();
    private final java.util.concurrent.locks.ReentrantLock running = new java.util.concurrent.locks.ReentrantLock();

    public record SourceStatus(String sourceId, Instant lastStartedAt, Instant lastFinishedAt,
                               int prsSynced, int findingsSeen, String lastError) {}

    public SyncEngine(PluginRegistry registry, ReviewStore store, TransactionTemplate tx,
                      CacheManager caches, ReviewLensConfig config, EscapeStore escapes,
                      GateService gates) {
        this.registry = registry;
        this.store = store;
        this.tx = tx;
        this.caches = caches;
        this.config = config;
        this.classifier = new OutcomeClassifier(config.dismissPhrases());
        this.escapes = escapes;
        this.gates = gates;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(this::runAll, config.syncInterval());
    }

    /** One sync cycle over all sources, each on its own thread so a slow host doesn't block others. */
    public void runAll() {
        if (!running.tryLock()) {
            log.info("sync already running; skipping this trigger");
            return;
        }
        try {
            runAllLocked();
        } finally {
            running.unlock();
        }
    }

    private void runAllLocked() {
        List<SourceConnector> sources = registry.sources();
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, sources.size()), r -> {
            Thread t = new Thread(r, "sync-source");
            t.setDaemon(true);
            return t;
        });
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (SourceConnector source : sources) {
                futures.add(pool.submit(() -> syncSource(source)));
            }
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception e) {
                    log.warn("sync task failed", e);
                }
            }
        } finally {
            pool.shutdown();
        }
        caches.getCacheNames().forEach(name -> {
            var cache = caches.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        });
    }

    void syncSource(SourceConnector source) {
        Instant started = Instant.now();
        int prs = 0;
        int findings = 0;
        String error = null;
        for (RepoRef repo : source.repositories()) {
            try {
                int[] counts = syncRepo(source, repo);
                prs += counts[0];
                findings += counts[1];
            } catch (RuntimeException e) {
                error = repo.fullName() + ": " + e.getMessage();
                log.warn("sync of {} from {} failed: {}", repo.fullName(), source.id(), e.getMessage());
            }
        }
        status.put(source.id(), new SourceStatus(source.id(), started, Instant.now(), prs, findings, error));
        if (prs > 0) {
            log.info("source {}: synced {} PR(s), {} finding(s) in {} ms", source.id(), prs, findings,
                    Duration.between(started, Instant.now()).toMillis());
        }
    }

    /** @return {prs synced, findings seen} */
    int[] syncRepo(SourceConnector source, RepoRef repo) {
        long repoId = store.repoId(repo);
        Instant cursor = store.cursor(repoId);
        Instant since = cursor != null ? cursor : Instant.now().minus(Duration.ofDays(config.backfillDays()));
        Instant newest = cursor;
        int prs = 0;
        int findings = 0;
        try (Stream<PullRequestSnapshot> stream = source.changedSince(repo, since)) {
            Iterator<PullRequestSnapshot> it = stream.iterator();
            while (it.hasNext()) {
                PullRequestSnapshot pr = it.next();
                Integer seen = tx.execute(s -> {
                    long prId = store.upsertPullRequest(repoId, pr);
                    int n = 0;
                    for (ReviewerAdapter reviewer : registry.reviewers()) {
                        List<ReviewStore.ClassifiedFinding> classified = reviewer.extract(pr).stream()
                                .map(f -> new ReviewStore.ClassifiedFinding(f, classifier.classify(pr, f)))
                                .toList();
                        store.replaceFindings(prId, reviewer.id(), classified);
                        n += classified.size();
                    }
                    return n;
                });
                findings += seen == null ? 0 : seen;
                prs++;
                if (pr.updatedAt() != null && (newest == null || pr.updatedAt().isAfter(newest))) {
                    newest = pr.updatedAt();
                }
            }
        }
        // The cursor only moves after every PR in this batch is stored, so a crash re-reads, never skips.
        store.saveCursor(repoId, newest);
        if (prs > 0) {
            // Findings that just became IGNORED may match fixes traced earlier.
            escapes.markEscapes(repoId);
            try {
                gates.evaluate(repo, repoId);
            } catch (RuntimeException e) {
                log.warn("gate evaluation for {} failed: {}", repo.fullName(), e.getMessage());
            }
        }
        return new int[] {prs, findings};
    }

    public List<SourceStatus> status() {
        return registry.sources().stream()
                .map(s -> status.getOrDefault(s.id(), new SourceStatus(s.id(), null, null, 0, 0, null)))
                .toList();
    }
}
