package dev.reviewlens.plugins.source.github;

import com.fasterxml.jackson.databind.JsonNode;
import dev.reviewlens.core.model.Annotation;
import dev.reviewlens.core.model.CiState;
import dev.reviewlens.core.model.Comment;
import dev.reviewlens.core.model.PrState;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.model.ReviewThread;
import dev.reviewlens.core.model.ReviewerStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Maps a GitHub GraphQL PullRequest node into the core's {@link PullRequestSnapshot}. */
final class GithubMapper {

    private final Set<String> botLogins;

    /** @param botLogins extra logins to treat as bots (e.g. AI tools that post as service users) */
    GithubMapper(Set<String> botLogins) {
        this.botLogins = botLogins.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    PullRequestSnapshot map(RepoRef repo, JsonNode pr) {
        String author = login(pr.path("author"));
        boolean draft = pr.path("isDraft").asBoolean(false);
        Instant createdAt = instant(pr.path("createdAt"));
        return new PullRequestSnapshot(
                repo,
                pr.path("id").asText(),
                pr.path("number").asInt(),
                pr.path("title").asText(""),
                pr.path("url").asText(""),
                author,
                state(pr.path("state").asText("OPEN")),
                draft,
                createdAt,
                readyAt(pr, draft, createdAt),
                instant(pr.path("updatedAt")),
                instant(pr.path("mergedAt")),
                instant(pr.path("closedAt")),
                pr.path("additions").asInt(0),
                pr.path("deletions").asInt(0),
                pr.path("changedFiles").asInt(0),
                ci(pr),
                reviewers(pr, author),
                threads(pr),
                annotations(pr),
                headSha(pr));
    }

    private static String headSha(JsonNode pr) {
        JsonNode commits = pr.path("commits").path("nodes");
        return commits.isArray() && !commits.isEmpty() ? commits.get(0).path("commit").path("oid").asText(null) : null;
    }

    private static PrState state(String s) {
        return switch (s) {
            case "MERGED" -> PrState.MERGED;
            case "CLOSED" -> PrState.CLOSED;
            default -> PrState.OPEN;
        };
    }

    /** Ready time = last "ready for review" event; otherwise creation time for non-drafts. */
    private static Instant readyAt(JsonNode pr, boolean draft, Instant createdAt) {
        for (JsonNode ev : pr.path("timelineItems").path("nodes")) {
            Instant t = instant(ev.path("createdAt"));
            if (t != null) {
                return t;
            }
        }
        return draft ? null : createdAt;
    }

    private static CiState ci(JsonNode pr) {
        JsonNode commits = pr.path("commits").path("nodes");
        if (!commits.isArray() || commits.isEmpty()) {
            return CiState.NONE;
        }
        JsonNode rollup = commits.get(0).path("commit").path("statusCheckRollup");
        if (rollup.isMissingNode() || rollup.isNull()) {
            return CiState.NONE;
        }
        return switch (rollup.path("state").asText("")) {
            case "SUCCESS" -> CiState.SUCCESS;
            case "FAILURE", "ERROR" -> CiState.FAILURE;
            case "PENDING", "EXPECTED" -> CiState.PENDING;
            default -> CiState.NONE;
        };
    }

    /**
     * Human reviewers: pending requests plus everyone who submitted a review. Bots (by GraphQL type
     * or configured login) and the PR author are excluded so AI reviewers never count as a human review.
     */
    private List<ReviewerStatus> reviewers(JsonNode pr, String author) {
        Map<String, ReviewerStatus> byLogin = new LinkedHashMap<>();
        for (JsonNode req : pr.path("reviewRequests").path("nodes")) {
            JsonNode who = req.path("requestedReviewer");
            String login = who.path("login").asText(null);
            if (login == null || isBot(who)) {
                continue; // team requests have no login; bots are not human reviewers
            }
            byLogin.put(login, new ReviewerStatus(login, true, null, null));
        }
        for (JsonNode review : pr.path("reviews").path("nodes")) {
            JsonNode who = review.path("author");
            String login = who.path("login").asText(null);
            String state = review.path("state").asText("");
            Instant submitted = instant(review.path("submittedAt"));
            if (login == null || isBot(who) || login.equalsIgnoreCase(author) || "PENDING".equals(state) || submitted == null) {
                continue;
            }
            ReviewerStatus prev = byLogin.get(login);
            Instant firstResponse = prev == null || prev.respondedAt() == null || submitted.isBefore(prev.respondedAt())
                    ? submitted : prev.respondedAt();
            boolean stillRequested = prev != null && prev.requested() && prev.respondedAt() == null;
            // Reviews arrive oldest first, so the last one seen is the latest state.
            byLogin.put(login, new ReviewerStatus(login, stillRequested, state, firstResponse));
        }
        return List.copyOf(byLogin.values());
    }

    private static List<ReviewThread> threads(JsonNode pr) {
        List<ReviewThread> out = new ArrayList<>();
        for (JsonNode t : pr.path("reviewThreads").path("nodes")) {
            List<Comment> comments = new ArrayList<>();
            for (JsonNode c : t.path("comments").path("nodes")) {
                JsonNode who = c.path("author");
                comments.add(new Comment(
                        c.path("id").asText(),
                        login(who),
                        "Bot".equals(who.path("__typename").asText()),
                        c.path("body").asText(""),
                        c.path("url").asText(null),
                        instant(c.path("createdAt")),
                        c.path("thumbsUp").path("totalCount").asInt(0),
                        c.path("thumbsDown").path("totalCount").asInt(0)));
            }
            out.add(new ReviewThread(
                    t.path("id").asText(),
                    t.path("path").asText(null),
                    t.hasNonNull("line") ? t.get("line").asInt() : null,
                    t.path("isResolved").asBoolean(false),
                    t.path("isOutdated").asBoolean(false),
                    comments));
        }
        return out;
    }

    private static List<Annotation> annotations(JsonNode pr) {
        List<Annotation> out = new ArrayList<>();
        JsonNode commits = pr.path("commits").path("nodes");
        if (!commits.isArray() || commits.isEmpty()) {
            return out;
        }
        for (JsonNode suite : commits.get(0).path("commit").path("checkSuites").path("nodes")) {
            for (JsonNode run : suite.path("checkRuns").path("nodes")) {
                String checkName = run.path("name").asText(null);
                for (JsonNode a : run.path("annotations").path("nodes")) {
                    JsonNode line = a.path("location").path("start").path("line");
                    out.add(new Annotation(
                            checkName,
                            a.path("path").asText(null),
                            line.isNumber() ? line.asInt() : null,
                            a.path("annotationLevel").asText(null),
                            a.path("title").asText(null),
                            a.path("message").asText(null)));
                }
            }
        }
        return out;
    }

    private boolean isBot(JsonNode actor) {
        return "Bot".equals(actor.path("__typename").asText())
                || botLogins.contains(actor.path("login").asText("").toLowerCase(Locale.ROOT));
    }

    private static String login(JsonNode actor) {
        String login = actor.path("login").asText(null);
        return login == null ? "ghost" : login; // deleted accounts appear as null authors
    }

    static Instant instant(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull() || node.asText().isBlank()) {
            return null;
        }
        return Instant.parse(node.asText());
    }
}
