package dev.reviewlens.app.scorecard;

import dev.reviewlens.core.config.PluginConfig;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewerCostTest {

    @Test
    void readsCostFromReviewerBlocksAndProRatesIt() {
        Map<String, ReviewerCost> costs = ReviewerCost.fromReviewers(List.of(
                new PluginConfig(Map.of("id", "a", "type", "comment-pattern", "cost", Map.of("monthly", 300))),
                new PluginConfig(Map.of("id", "b", "type", "comment-pattern"))));
        assertThat(costs).containsOnlyKeys("a");
        ReviewerCost a = costs.get("a");
        assertThat(a.currency()).isEqualTo("USD");
        assertThat(a.forDays(30)).isEqualTo(300.0);
        assertThat(a.forDays(7)).isEqualTo(70.0);
        assertThat(a.perUseful(30, 40)).isEqualTo(7.5);
        assertThat(a.perUseful(30, 0)).isNull();
    }

    @Test
    void scoreUsesFixedPlusEscapedAsUseful() {
        OutcomeCounts c = OutcomeCounts.of("a", 0, 8, 2, 0, 5, 0, 2); // useful = 8 fixed + 2 escaped
        ReviewerScore s = ReviewerScore.of("a", c, 10, 1000, new ReviewerCost(300, "USD"), 30);
        assertThat(s.costInWindow()).isEqualTo(300.0);
        assertThat(s.costPerUsefulFinding()).isEqualTo(30.0);
        assertThat(ReviewerScore.of("a", c, 10, 1000).costPerUsefulFinding()).isNull();
    }

    @Test
    void rejectsNonNumericCost() {
        assertThatThrownBy(() -> ReviewerCost.fromReviewers(List.of(
                new PluginConfig(Map.of("id", "a", "type", "x", "cost", Map.of("monthly", "lots"))))))
                .hasMessageContaining("'cost.monthly' must be a number");
    }
}
