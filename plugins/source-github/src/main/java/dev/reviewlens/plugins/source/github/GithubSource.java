package dev.reviewlens.plugins.source.github;

import com.fasterxml.jackson.databind.JsonNode;
import dev.reviewlens.core.escape.BlameMapper;
import dev.reviewlens.core.escape.DiffLines;
import dev.reviewlens.core.escape.FixRules;
import dev.reviewlens.core.model.FixTrace;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.port.Capability;
import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.ReplayInput;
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
        Set<Capability> caps = EnumSet.of(Capability.RESOLVABLE_THREADS, Capability.FIX_HISTORY);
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

    /** Resolves numbers to node ids (50 per query, using aliases), then reuses the detail query. */
    @Override
    public List<PullRequestSnapshot> pullRequests(RepoRef repo, java.util.Collection<Integer> numbers) {
        List<Integer> sorted = numbers.stream().distinct().sorted().toList();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i += 50) {
            List<Integer> chunk = sorted.subList(i, Math.min(sorted.size(), i + 50));
            StringBuilder q = new StringBuilder("query($owner: String!, $name: String!) { rateLimit { limit remaining resetAt } "
                    + "repository(owner: $owner, name: $name) {");
            for (int n : chunk) {
                q.append(" p").append(n).append(": pullRequest(number: ").append(n).append(") { id }");
            }
            q.append(" } }");
            JsonNode r = client.query(q.toString(), Map.of("owner", repo.owner(), "name", repo.name())).path("repository");
            for (int n : chunk) {
                JsonNode node = r.path("p" + n);
                if (node.hasNonNull("id")) {
                    ids.add(node.get("id").asText());
                }
            }
        }
        return details(repo, ids);
    }

    /** Only the first page or two of the PR list, so sampling a busy repo stays cheap. */
    @Override
    public List<PullRequestSnapshot> recentPullRequests(RepoRef repo, int limit) {
        return details(repo, listChanged(repo, null, limit));
    }

    private List<PullRequestSnapshot> details(RepoRef repo, List<String> ids) {
        Features f = features();
        String detail = GithubQueries.detail(f.ciRollup(), f.annotations());
        List<PullRequestSnapshot> out = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i += DETAIL_BATCH) {
            JsonNode nodes = client.query(detail, Map.of("ids", ids.subList(i, Math.min(ids.size(), i + DETAIL_BATCH)))).path("nodes");
            for (JsonNode node : nodes) {
                if (node != null && !node.isNull() && node.hasNonNull("id")) {
                    out.add(mapper.map(repo, node));
                }
            }
        }
        return out;
    }

    @Override
    public List<FixTrace> traceFixes(RepoRef repo, Instant since, FixRules rules) {
        List<FixTrace> out = new ArrayList<>();
        for (JsonNode fix : listFixCandidates(repo, since, rules)) {
            int number = fix.path("number").asInt();
            String baseOid = fix.path("baseRefOid").asText(null);
            if (baseOid == null) {
                continue;
            }
            Map<String, Integer> perPrPath = new LinkedHashMap<>(); // "pr\u0000path" -> lines
            int files = 0;
            for (JsonNode file : client.rest("/repos/" + repo.owner() + "/" + repo.name() + "/pulls/" + number
                    + "/files?per_page=100")) {
                String status = file.path("status").asText("");
                if ("added".equals(status) || !file.hasNonNull("patch")) {
                    continue; // new files have no history; binary/huge files have no patch
                }
                if (++files > rules.maxFilesPerFix()) {
                    break;
                }
                String path = file.hasNonNull("previous_filename") ? file.get("previous_filename").asText() : file.path("filename").asText();
                var lines = DiffLines.oldChangedLines(file.get("patch").asText());
                if (lines.isEmpty()) {
                    continue;
                }
                List<BlameMapper.Range> ranges = blame(repo, baseOid, path);
                BlameMapper.linesByPr(lines, ranges, number)
                        .forEach((pr, n) -> perPrPath.merge(pr + "\u0000" + path, n, Integer::sum));
            }
            List<FixTrace.IntroducedChange> introduced = new ArrayList<>();
            perPrPath.forEach((key, n) -> {
                int sep = key.indexOf('\u0000');
                introduced.add(new FixTrace.IntroducedChange(Integer.parseInt(key.substring(0, sep)), key.substring(sep + 1), n));
            });
            out.add(new FixTrace(repo, number, fix.path("url").asText(), fix.path("title").asText(""),
                    GithubMapper.instant(fix.path("mergedAt")), fix.path("reason").asText(), introduced));
        }
        return out;
    }

    /** Merged PRs since {@code since} that the rules consider bug fixes, newest first, capped. */
    List<JsonNode> listFixCandidates(RepoRef repo, Instant since, FixRules rules) {
        List<JsonNode> out = new ArrayList<>();
        String cursor = null;
        while (out.size() < rules.maxFixPrs()) {
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("owner", repo.owner());
            vars.put("name", repo.name());
            vars.put("cursor", cursor);
            JsonNode page = client.query(GithubQueries.FIX_LIST, vars).path("repository").path("pullRequests");
            for (JsonNode pr : page.path("nodes")) {
                Instant updated = GithubMapper.instant(pr.path("updatedAt"));
                if (since != null && updated != null && !updated.isAfter(since)) {
                    return out;
                }
                Instant merged = GithubMapper.instant(pr.path("mergedAt"));
                if (merged == null || (since != null && !merged.isAfter(since))) {
                    continue;
                }
                Set<String> labels = new HashSet<>();
                pr.path("labels").path("nodes").forEach(l -> labels.add(l.path("name").asText()));
                String reason = rules.matchReason(pr.path("title").asText(""), labels);
                if (reason != null) {
                    ((com.fasterxml.jackson.databind.node.ObjectNode) pr).put("reason", reason);
                    out.add(pr);
                    if (out.size() >= rules.maxFixPrs()) {
                        return out;
                    }
                }
            }
            if (!page.path("pageInfo").path("hasNextPage").asBoolean(false)) {
                return out;
            }
            cursor = page.path("pageInfo").path("endCursor").asText();
        }
        return out;
    }

    private List<BlameMapper.Range> blame(RepoRef repo, String oid, String path) {
        JsonNode data = client.query(GithubQueries.BLAME,
                Map.of("owner", repo.owner(), "name", repo.name(), "oid", oid, "path", path));
        List<BlameMapper.Range> ranges = new ArrayList<>();
        for (JsonNode r : data.path("repository").path("object").path("blame").path("ranges")) {
            JsonNode prs = r.path("commit").path("associatedPullRequests").path("nodes");
            Integer pr = prs.isArray() && !prs.isEmpty() ? prs.get(0).path("number").asInt() : null;
            ranges.add(new BlameMapper.Range(r.path("startingLine").asInt(), r.path("endingLine").asInt(), pr));
        }
        return ranges;
    }

    /** Phase 1: ids of PRs updated after {@code since}, newest first. Stops paging at the cursor. */
    List<String> listChanged(RepoRef repo, Instant since) {
        return listChanged(repo, since, Integer.MAX_VALUE);
    }

    List<String> listChanged(RepoRef repo, Instant since, int max) {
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
            int before = ids.size();
            for (JsonNode node : page.path("nodes")) {
                Instant updated = GithubMapper.instant(node.path("updatedAt"));
                if (since != null && updated != null && !updated.isAfter(since)) {
                    return ids; // ordered newest first: everything after this is older
                }
                if (seen.add(node.path("id").asText())) {
                    ids.add(node.path("id").asText());
                    if (ids.size() >= max) {
                        return ids;
                    }
                }
            }
            if (!page.path("pageInfo").path("hasNextPage").asBoolean(false) || ids.size() == before) {
                return ids; // last page, or a page with nothing new (never loop on a repeated page)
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

    /** REST: the PR itself, then its files (up to 300, GitHub's cap for this endpoint). */
    @Override
    public ReplayInput replayInput(RepoRef repo, int number) {
        String base = "/repos/" + repo.owner() + "/" + repo.name() + "/pulls/" + number;
        JsonNode pr = client.rest(base);
        List<ReplayInput.FileDiff> files = new ArrayList<>();
        for (int page = 1; page <= 3; page++) {
            JsonNode batch = client.rest(base + "/files?per_page=100&page=" + page);
            for (JsonNode f : batch) {
                files.add(new ReplayInput.FileDiff(f.path("filename").asText(), f.path("status").asText(),
                        f.hasNonNull("patch") ? f.get("patch").asText() : ""));
            }
            if (batch.size() < 100) {
                break;
            }
        }
        return new ReplayInput(repo, number, pr.path("title").asText(""), pr.path("body").asText(""), files);
    }
}
