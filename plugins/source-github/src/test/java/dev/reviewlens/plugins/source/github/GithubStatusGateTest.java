package dev.reviewlens.plugins.source.github;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.port.Gate;
import dev.reviewlens.core.port.GateDecision;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GithubStatusGateTest {

    @Test
    void publishesACommitStatus() throws Exception {
        try (FakeGithub github = new FakeGithub()) {
            Gate gate = new GithubStatusGateFactory().create(new PluginConfig(Map.of("id", "gate", "type", "github-status",
                    "graphqlUrl", github.endpoint().toString(), "auth", Map.of("token", "gate-token"))));
            gate.publish(new GateDecision(new RepoRef("g", "acme/widgets"), 2, "head222", GateDecision.State.FAILURE,
                    "2 open high-severity findings from trusted AI reviewers", "http://dash/prs/1"));
            assertThat(github.requests).anySatisfy(r -> assertThat(r)
                    .startsWith("POST /api/v3/repos/acme/widgets/statuses/head222 ")
                    .contains("\"state\":\"failure\"")
                    .contains("\"context\":\"review-dashboard/ai-findings\"")
                    .contains("\"target_url\":\"http://dash/prs/1\""));
            assertThat(github.authHeaders).contains("bearer gate-token");
        }
    }

    @Test
    void providesAPrForReplay() throws Exception {
        try (FakeGithub github = new FakeGithub()) {
            var source = new GithubSourceFactory().create(new PluginConfig(Map.of("id", "g", "type", "github",
                    "graphqlUrl", github.endpoint().toString(), "auth", Map.of("token", "t"), "repos", java.util.List.of("acme/widgets"))));
            var input = source.replayInput(new RepoRef("g", "acme/widgets"), 2);
            assertThat(input.title()).isEqualTo("Rate limit partners per tier");
            assertThat(input.files()).extracting(f -> f.path()).containsExactly("src/RateLimitFilter.java", "img/logo.png");
            assertThat(input.files().get(1).patch()).isEmpty();
        }
    }

    @Test
    void requiresAToken() {
        assertThatThrownBy(() -> new GithubStatusGateFactory().create(new PluginConfig(Map.of("id", "gate", "type", "github-status"))))
                .hasMessageContaining("auth.token is empty");
    }
}
