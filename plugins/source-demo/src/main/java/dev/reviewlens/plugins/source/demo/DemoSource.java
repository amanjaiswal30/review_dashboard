package dev.reviewlens.plugins.source.demo;

import dev.reviewlens.core.escape.FixRules;
import dev.reviewlens.core.model.FixTrace;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.port.Capability;
import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.ReplayInput;
import dev.reviewlens.core.port.SourceConnector;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** A code host made of synthetic history, so every dashboard page has something to show. Nothing leaves the machine. */
public final class DemoSource implements SourceConnector {

    private final String id;
    private final Map<String, DemoData> repos;

    DemoSource(String id, Map<String, DemoData> repos) {
        this.id = id;
        this.repos = repos;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public Set<Capability> capabilities() {
        return EnumSet.of(Capability.RESOLVABLE_THREADS, Capability.FIX_HISTORY);
    }

    @Override
    public List<RepoRef> repositories() {
        return repos.values().stream().map(DemoData::repo).toList();
    }

    @Override
    public Stream<PullRequestSnapshot> changedSince(RepoRef repo, Instant since) {
        return data(repo).prs().stream()
                .filter(p -> p.updatedAt().isAfter(since))
                .sorted(Comparator.comparing(PullRequestSnapshot::updatedAt));
    }

    @Override
    public List<FixTrace> traceFixes(RepoRef repo, Instant since, FixRules rules) {
        return data(repo).fixes().stream()
                .filter(f -> !f.mergedAt().isBefore(since) && rules.matchReason(f.title(), Set.of()) != null)
                .sorted(Comparator.comparing(FixTrace::mergedAt).reversed())
                .limit(rules.maxFixPrs())
                .toList();
    }

    @Override
    public ReplayInput replayInput(RepoRef repo, int number) {
        return data(repo).replayInput(number);
    }

    private DemoData data(RepoRef repo) {
        DemoData d = repos.get(repo.fullName());
        if (d == null) {
            throw new IllegalArgumentException("unknown demo repo " + repo.fullName());
        }
        return d;
    }

    @Override
    public HealthReport check() {
        long prs = repos.values().stream().mapToLong(d -> d.prs().size()).sum();
        long fixes = repos.values().stream().mapToLong(d -> d.fixes().size()).sum();
        return HealthReport.ok("synthetic data: " + repos.size() + " repos, " + prs + " PRs, " + fixes + " bug fixes");
    }

    static Instant anchor() {
        // Fixed within a day, so restarting the app on the same day reproduces the same history.
        return Instant.now().truncatedTo(java.time.temporal.ChronoUnit.DAYS).plus(Duration.ofHours(6));
    }
}
