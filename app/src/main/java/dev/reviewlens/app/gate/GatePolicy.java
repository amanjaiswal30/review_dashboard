package dev.reviewlens.app.gate;

import dev.reviewlens.app.scorecard.ReviewerScore;
import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.model.Severity;
import dev.reviewlens.core.port.GateDecision;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * When a gate fails a PR. Read from the gate's own config block:
 * <ul>
 *   <li>{@code repos} — which repositories the gate applies to (required; {@code "*"} = all). Opt-in on purpose.</li>
 *   <li>{@code severities} — finding severities that block (default CRITICAL, HIGH).</li>
 *   <li>{@code minFixRate} — only reviewers whose findings get fixed at least this often (percent, last 90 days,
 *       with enough closed findings) can block. Default 30. This is what keeps a noisy bot from blocking merges.</li>
 *   <li>{@code dryRun} — record decisions but don't publish them (default true).</li>
 *   <li>{@code dashboardUrl} — base URL used for the status link.</li>
 * </ul>
 */
public record GatePolicy(String gateId, Set<String> repos, Set<Severity> severities, double minFixRate, boolean dryRun,
                         String dashboardUrl) {

    public static final int TRUST_WINDOW_DAYS = 90;

    public static GatePolicy from(PluginConfig c) {
        List<String> repos = c.stringList("repos");
        if (repos.isEmpty()) {
            throw c.error("'repos' is required for a gate: list the repositories it may block, or \"*\" for all");
        }
        List<String> sev = c.stringList("severities");
        Set<Severity> severities = (sev.isEmpty() ? List.of("CRITICAL", "HIGH") : sev).stream()
                .map(Severity::parse).collect(Collectors.toCollection(() -> java.util.EnumSet.noneOf(Severity.class)));
        double minFixRate = c.integer("minFixRate", 30);
        boolean dryRun = !"false".equalsIgnoreCase(c.string("dryRun", "true"));
        String url = c.string("dashboardUrl", null);
        return new GatePolicy(c.id(), new TreeSet<>(repos), severities, minFixRate, dryRun,
                url == null ? null : url.replaceAll("/+$", ""));
    }

    public boolean appliesTo(String repoFullName) {
        return repos.contains("*") || repos.stream().anyMatch(r -> r.equalsIgnoreCase(repoFullName));
    }

    /** Reviewers trusted to block: enough closed findings, and a fix rate at or above the threshold. */
    public Set<String> trusted(List<ReviewerScore> scores) {
        return scores.stream()
                .filter(s -> !s.counts().lowSample() && s.counts().fixRate() != null && s.counts().fixRate() >= minFixRate)
                .map(ReviewerScore::reviewerId)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** @param openByReviewer open blocking-severity findings on the PR, per trusted reviewer */
    public GateDecision.State state(Map<String, Long> openByReviewer) {
        return openByReviewer.values().stream().mapToLong(Long::longValue).sum() > 0
                ? GateDecision.State.FAILURE : GateDecision.State.SUCCESS;
    }

    public String describe(Map<String, Long> openByReviewer, Set<String> trusted) {
        long n = openByReviewer.values().stream().mapToLong(Long::longValue).sum();
        String sev = severities.stream().map(s -> s.name().toLowerCase()).collect(Collectors.joining("/"));
        if (n > 0) {
            return n + " " + sev + " AI comment" + (n == 1 ? "" : "s") + " from " + String.join(", ", openByReviewer.keySet())
                    + " still unanswered: fix the code, reply, or resolve " + (n == 1 ? "it" : "them");
        }
        if (trusted.isEmpty()) {
            return "No AI bot has earned trust yet (needs " + (int) minFixRate + "% of its comments acted on), so not blocking";
        }
        return "No unanswered " + sev + " comments from trusted AI bots";
    }
}
