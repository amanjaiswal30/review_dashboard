package dev.reviewlens.plugins.source.github;

import com.fasterxml.jackson.databind.JsonNode;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.port.Capability;
import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.SourceConnector;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Source connector for any GitHub: github.com, Enterprise Cloud (incl. GHE.com) and Enterprise
 * Server. Two-phase sync: LIST (ids + updatedAt, ~1 point per page) then DETAIL only for changed PRs.
 */
public final class GithubSource implements SourceConnector {

    static final int DETAIL_BATCH = 10;

    private final String id;
    private final GithubClient client;
    private final GithubMapper mapper;
    private final List<RepoRef> repos;

    private volatile Features features; // probed lazily, once

    record Features(boolean ciRollup, boolean annotations, String viewer) {}

    GithubSource(String id, GithubClient client, GithubMapper mapper, List<String> repos) {
        this.id = id;
        this.client = client;
        this.mapper = mapper;
        this.repos = repos.stream().map(r -> new RepoRef(id, r)).toList();
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public Set<Capability> capabilities() {
        Set<Capability> caps = EnumSet.of(Capability.RESOLVABLE_THREADS);
        Features f = features;
        if (f == null || f.annotations()) {
            caps.add(Capability.CHECK_ANNOTATIONS);
        }
        return caps;
    }

    @Override
    public List<RepoRef> repositories() {
        return repos;
    }

    @Override
    public HealthReport check() {
        try {
            Features f = features();
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("viewer", f.viewer());
            details.put("ciRollup", f.ciRollup());
            details.put("checkAnnotations", f.annotations());
            client.lastRateLimit().ifPresent(rl -> details.put("rateLimitRemaining", rl.remaining() + "/" + rl.limit()));

            List<String> missing = new ArrayList<>();
            for (RepoRef repo : repos) {
                JsonNode data = client.query("query($owner: String!, $name: String!) { rateLimit { limit remaining resetAt } "
                        + "repository(owner: $owner, name: $name) { nameWithOwner } }",
                        Map.of("owner", repo.owner(), "name", repo.name()));
                if (data.path("repository").isNull() || data.path("repository").isMissingNode()) {
                    missing.add(repo.fullName());
                }
            }
            details.put("repos", repos.size() - missing.size() + "/" + repos.size() + " visible");
            if (!missing.isEmpty()) {
                return new HealthReport(HealthReport.Status.FAIL, "cannot see " + missing + " as " + f.viewer(), details);
            }
            return HealthReport.ok("connected as " + f.viewer() + ", " + repos.size() + " repos", details);
        } catch (GithubApiException e) {
            return HealthReport.fail(e.getMessage());
        } catch (RuntimeException e) {
            return HealthReport.fail("unexpected error: " + e);
        }
    }

    @Override
    public Stream<PullRequestSnapshot> changedSince(RepoRef repo, Instant since) {
        List<String> changedIds = listChanged(repo, since);
        if (changedIds.isEmpty()) {
            return Stream.empty();
        }
        Features f = features();
        String detail = GithubQueries.detail(f.ciRollup(), f.annotations());
        List<PullRequestSnapshot> out = new ArrayList<>(changedIds.size());
        for (int i = 0; i < changedIds.size(); i += DETAIL_BATCH) {
            List<String> batch = changedIds.subList(i, Math.min(changedIds.size(), i + DETAIL_BATCH));
            JsonNode nodes = client.query(detail, Map.of("ids", batch)).path("nodes");
            for (JsonNode node : nodes) {
                if (node != null && !node.isNull() && node.hasNonNull("id")) {
                    out.add(mapper.map(repo, node));
                }
            }
        }
        out.sort(Comparator.comparing(PullRequestSnapshot::updatedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return out.stream();
    }

    /** Phase 1: ids of PRs updated after {@code since}, newest first. Stops paging at the cursor. */
    List<String> listChanged(RepoRef repo, Instant since) {
        List<String> ids = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String cursor = null;
        while (true) {
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("owner", repo.owner());
            vars.put("name", repo.name());
            vars.put("cursor", cursor);
            JsonNode data = client.query(GithubQueries.LIST, vars);
            JsonNode repository = data.path("repository");
            if (repository.isNull() || repository.isMissingNode()) {
                throw new GithubApiException("repository " + repo.fullName() + " not found or not visible to this token", false);
            }
            JsonNode page = repository.path("pullRequests");
            for (JsonNode node : page.path("nodes")) {
                Instant updated = GithubMapper.instant(node.path("updatedAt"));
                if (since != null && updated != null && !updated.isAfter(since)) {
                    return ids; // ordered newest first: everything after this is older
                }
                if (seen.add(node.path("id").asText())) {
                    ids.add(node.path("id").asText());
                }
            }
            if (!page.path("pageInfo").path("hasNextPage").asBoolean(false)) {
                return ids;
            }
            cursor = page.path("pageInfo").path("endCursor").asText();
        }
    }

    private Features features() {
        Features f = features;
        if (f == null) {
            synchronized (this) {
                if (features == null) {
                    features = probe();
                }
                f = features;
            }
        }
        return f;
    }

    private Features probe() {
        JsonNode data = client.query(GithubQueries.PROBE, Map.of());
        Set<String> commitFields = new HashSet<>();
        for (JsonNode field : data.path("commitType").path("fields")) {
            commitFields.add(field.path("name").asText());
        }
        return new Features(
                commitFields.contains("statusCheckRollup"),
                commitFields.contains("checkSuites"),
                data.path("viewer").path("login").asText("?"));
    }
}
