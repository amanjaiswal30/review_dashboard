package dev.reviewlens.app.gate;

import dev.reviewlens.app.scorecard.OutcomeCounts;
import dev.reviewlens.app.scorecard.ReviewerScore;
import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.model.Severity;
import dev.reviewlens.core.port.GateDecision;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GatePolicyTest {

    private static PluginConfig cfg(Map<String, Object> extra) {
        var m = new java.util.HashMap<String, Object>(Map.of("id", "gate", "type", "github-status"));
        m.putAll(extra);
        return new PluginConfig(m);
    }

    private static ReviewerScore score(String id, long fixed, long dismissed) {
        return ReviewerScore.of(id, OutcomeCounts.of(id, 0, fixed, dismissed, 0, 0, 0), 1, 100);
    }

    @Test
    void defaultsAreSafe() {
        GatePolicy p = GatePolicy.from(cfg(Map.of("repos", List.of("acme/widgets"))));
        assertThat(p.dryRun()).isTrue();
        assertThat(p.severities()).containsExactlyInAnyOrder(Severity.CRITICAL, Severity.HIGH);
        assertThat(p.minFixRate()).isEqualTo(30);
        assertThat(p.appliesTo("ACME/widgets")).isTrue();
        assertThat(p.appliesTo("acme/other")).isFalse();
    }

    @Test
    void reposAreRequired() {
        assertThatThrownBy(() -> GatePolicy.from(cfg(Map.of()))).hasMessageContaining("'repos' is required");
    }

    @Test
    void onlyReviewersWithATrackRecordCanBlock() {
        GatePolicy p = GatePolicy.from(cfg(Map.of("repos", List.of("*"), "minFixRate", 40, "dryRun", false)));
        Set<String> trusted = p.trusted(List.of(
                score("good-bot", 6, 4),    // 60% fixed, 10 closed
                score("noisy-bot", 2, 18),  // 10% fixed
                score("new-bot", 3, 0)));   // 100% but only 3 closed: low sample
        assertThat(trusted).containsExactly("good-bot");
        assertThat(p.dryRun()).isFalse();
        assertThat(p.appliesTo("any/repo")).isTrue();
    }

    @Test
    void failsOnlyWhenTrustedFindingsAreOpen() {
        GatePolicy p = GatePolicy.from(cfg(Map.of("repos", List.of("*"))));
        assertThat(p.state(Map.of())).isEqualTo(GateDecision.State.SUCCESS);
        assertThat(p.state(Map.of("good-bot", 2L))).isEqualTo(GateDecision.State.FAILURE);
        assertThat(p.describe(Map.of("good-bot", 2L), Set.of("good-bot"))).startsWith("2 critical/high AI comments from good-bot still unanswered");
        assertThat(p.describe(Map.of(), Set.of())).contains("not blocking");
    }
}
