package dev.reviewlens.plugins.source.github;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.config.PluginConfigException;
import dev.reviewlens.core.escape.FixRules;
import dev.reviewlens.core.model.CiState;
import dev.reviewlens.core.model.FixTrace;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.model.ReviewerStatus;
import dev.reviewlens.core.port.Capability;
import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.SourceConnector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GithubSourceTest {

    private FakeGithub github;
    private SourceConnector source;

    @BeforeEach
    void start() throws Exception {
        github = new FakeGithub();
        source = new GithubSourceFactory().create(new PluginConfig(config(github.endpoint().toString())));
    }

    @AfterEach
    void stop() {
        github.close();
    }

    static Map<String, Object> config(String url) {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("id", "test-github");
        raw.put("type", "github");
        raw.put("graphqlUrl", url);
        raw.put("auth", Map.of("type", "token", "token", "secret-token"));
        raw.put("repos", List.of("acme/widgets"));
        return raw;
    }

    @Test
    void fetchesOnlyPullRequestsNewerThanCursor() {
        RepoRef repo = source.repositories().get(0);
        List<PullRequestSnapshot> prs;
        try (Stream<PullRequestSnapshot> s = source.changedSince(repo, Instant.parse("2026-02-15T00:00:00Z"))) {
            prs = s.toList();
        }
        assertThat(prs).extracting(PullRequestSnapshot::number).containsExactly(2, 1);
        // the LIST query stopped at the cursor, so no second page was requested
        assertThat(github.requests.stream().filter(r -> r.contains("pullRequests(first: 50"))).hasSize(1);
        assertThat(github.authHeaders).allMatch("bearer secret-token"::equals);
    }

    @Test
    void mapsPullRequestFields() {
        PullRequestSnapshot pr = fetch().get(0);
        assertThat(pr.repo()).isEqualTo(new RepoRef("test-github", "acme/widgets"));
        assertThat(pr.title()).isEqualTo("Add rate-limit tiers");
        assertThat(pr.author()).isEqualTo("rahul");
        assertThat(pr.readyAt()).isEqualTo(Instant.parse("2026-03-01T09:00:00Z"));
        assertThat(pr.additions()).isEqualTo(842);
        assertThat(pr.ci()).isEqualTo(CiState.FAILURE);
        assertThat(pr.headSha()).isEqualTo("head222");
    }

    @Test
    void excludesBotsAndAuthorFromHumanReviewers() {
        PullRequestSnapshot pr = fetch().get(0);
        assertThat(pr.reviewers()).extracting(ReviewerStatus::login).containsExactly("arjun", "meera");
        ReviewerStatus meera = pr.reviewers().get(1);
        assertThat(meera.state()).isEqualTo("APPROVED");
        assertThat(meera.respondedAt()).isEqualTo(Instant.parse("2026-03-01T12:00:00Z"));
        assertThat(pr.firstReviewAt()).isEqualTo(Instant.parse("2026-03-01T12:00:00Z"));
    }

    @Test
    void mapsThreadsAndAnnotations() {
        PullRequestSnapshot pr = fetch().get(0);
        assertThat(pr.threads()).hasSize(3);
        assertThat(pr.threads().get(0).firstComment().author()).isEqualTo("review-bot");
        assertThat(pr.threads().get(0).firstComment().authorIsBot()).isTrue();
        assertThat(pr.threads().get(0).outdated()).isTrue();
        assertThat(pr.threads().get(1).line()).isNull();
        assertThat(pr.threads().get(1).outdated()).isFalse();
        // replies and reactions
        assertThat(pr.threads().get(2).replies()).singleElement()
                .satisfies(r -> assertThat(r.author()).isEqualTo("rahul"));
        assertThat(pr.threads().get(2).firstComment().thumbsDown()).isEqualTo(1);
        assertThat(pr.annotations()).singleElement()
                .satisfies(a -> {
                    assertThat(a.checkName()).isEqualTo("AI Review");
                    assertThat(a.level()).isEqualTo("FAILURE");
                    assertThat(a.line()).isEqualTo(10);
                });
    }

    @Test
    void handlesDraftsAndDeletedAuthors() {
        PullRequestSnapshot draft = fetch().get(1);
        assertThat(draft.draft()).isTrue();
        assertThat(draft.readyAt()).isNull();
        assertThat(draft.author()).isEqualTo("ghost");
        assertThat(draft.ci()).isEqualTo(CiState.NONE);
    }

    @Test
    void selfCheckReportsViewerAndRepos() {
        HealthReport report = source.check();
        assertThat(report.status()).isEqualTo(HealthReport.Status.OK);
        assertThat(report.summary()).contains("octo-dev");
        assertThat(source.capabilities()).contains(Capability.CHECK_ANNOTATIONS);
    }

    @Test
    void selfCheckReportsBadToken() {
        github.forcedStatus = 401;
        assertThat(source.check().status()).isEqualTo(HealthReport.Status.FAIL);
        assertThat(source.check().summary()).contains("401");
    }

    @Test
    void tracesFixPrsBackToTheIntroducingPr() {
        List<FixTrace> traces = source.traceFixes(source.repositories().get(0),
                Instant.parse("2026-02-15T00:00:00Z"), FixRules.defaults());
        // PR 6 is docs (not a fix); PR 3 is before the window
        assertThat(traces).singleElement().satisfies(t -> {
            assertThat(t.number()).isEqualTo(5);
            assertThat(t.reason()).isEqualTo("title");
            // old line 50 was changed; blame says PR #2 wrote it. Added files and files without a patch are skipped.
            assertThat(t.introduced()).containsExactly(new FixTrace.IntroducedChange(2, "src/RateLimitFilter.java", 1));
        });
        assertThat(github.requests).contains("REST /api/v3/repos/acme/widgets/pulls/5/files");
        assertThat(source.capabilities()).contains(Capability.FIX_HISTORY);
    }

    @Test
    void derivesRestBaseFromGraphqlUrl() {
        assertThat(GithubSourceFactory.deriveRestBase("https://api.github.com/graphql")).isEqualTo("https://api.github.com");
        assertThat(GithubSourceFactory.deriveRestBase("https://ghe.corp/api/graphql")).isEqualTo("https://ghe.corp/api/v3");
        assertThat(GithubSourceFactory.deriveRestBase("https://api.acme.ghe.com/graphql")).isEqualTo("https://api.acme.ghe.com");
    }

    @Test
    void rejectsMissingTokenAndBadRepoNames() {
        Map<String, Object> noToken = config("https://ghe.example/api/graphql");
        noToken.put("auth", Map.of("type", "token", "token", ""));
        assertThatThrownBy(() -> new GithubSourceFactory().create(new PluginConfig(noToken)))
                .isInstanceOf(PluginConfigException.class).hasMessageContaining("auth.token is empty");

        Map<String, Object> badRepo = config("https://ghe.example/api/graphql");
        badRepo.put("repos", List.of("just-a-name"));
        assertThatThrownBy(() -> new GithubSourceFactory().create(new PluginConfig(badRepo)))
                .hasMessageContaining("owner/name");
    }

    private List<PullRequestSnapshot> fetch() {
        try (Stream<PullRequestSnapshot> s = source.changedSince(source.repositories().get(0), Instant.parse("2026-02-15T00:00:00Z"))) {
            return s.toList();
        }
    }
}
