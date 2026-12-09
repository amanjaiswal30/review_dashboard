package dev.reviewlens.core.testkit;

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
import java.util.List;

/** Small builder for PR snapshots in plugin tests. */
public final class TestSnapshots {

    public static final Instant T0 = Instant.parse("2026-01-05T09:00:00Z");

    private final List<ReviewThread> threads = new ArrayList<>();
    private final List<Annotation> annotations = new ArrayList<>();
    private final List<ReviewerStatus> reviewers = new ArrayList<>();
    private String author = "alice";
    private PrState state = PrState.OPEN;
    private int number = 1;

    private TestSnapshots() {}

    public static TestSnapshots pr() {
        return new TestSnapshots();
    }

    public static PullRequestSnapshot empty() {
        return pr().build();
    }

    public TestSnapshots number(int n) {
        this.number = n;
        return this;
    }

    public TestSnapshots author(String login) {
        this.author = login;
        return this;
    }

    public TestSnapshots state(PrState s) {
        this.state = s;
        return this;
    }

    /** Adds a thread whose first comment is by {@code commenter}. */
    public TestSnapshots thread(String id, String commenter, String body, String path, Integer line, boolean resolved) {
        Comment c = new Comment("c-" + id, commenter, commenter.endsWith("[bot]"), body,
                "https://example.test/pr/" + number + "#c-" + id, T0.plusSeconds(60L * threads.size()));
        threads.add(new ReviewThread("t-" + id, path, line, resolved, List.of(c)));
        return this;
    }

    /**
     * Adds a thread with full detail. Each reply is written "author|text"; authors ending in [bot] are bots.
     */
    public TestSnapshots threadFull(String id, String commenter, String body, boolean resolved, boolean outdated,
                                    int thumbsUp, int thumbsDown, String... replies) {
        List<Comment> comments = new ArrayList<>();
        Instant t = T0.plusSeconds(60L * threads.size());
        comments.add(new Comment("c-" + id, commenter, commenter.endsWith("[bot]"), body,
                "https://example.test/pr/" + number + "#c-" + id, t, thumbsUp, thumbsDown));
        int i = 1;
        for (String reply : replies) {
            String[] parts = reply.split("\\|", 2);
            comments.add(new Comment("c-" + id + "-r" + i, parts[0], parts[0].endsWith("[bot]"), parts[1],
                    "https://example.test/pr/" + number + "#c-" + id + "-r" + i, t.plusSeconds(10L * i), 0, 0));
            i++;
        }
        threads.add(new ReviewThread("t-" + id, "src/File" + id + ".java", 10, resolved, outdated, comments));
        return this;
    }

    public TestSnapshots annotation(String checkName, String level, String path, Integer line, String title, String message) {
        annotations.add(new Annotation(checkName, path, line, level, title, message));
        return this;
    }

    public TestSnapshots reviewer(String login, boolean requested, String state, Instant respondedAt) {
        reviewers.add(new ReviewerStatus(login, requested, state, respondedAt));
        return this;
    }

    public PullRequestSnapshot build() {
        return new PullRequestSnapshot(
                new RepoRef("test-source", "acme/widgets"),
                "PR_" + number, number, "Test PR " + number,
                "https://example.test/acme/widgets/pull/" + number, author, state, false,
                T0, T0, T0.plusSeconds(3600), null, null,
                10, 2, 1, CiState.SUCCESS, reviewers, threads, annotations);
    }
}
