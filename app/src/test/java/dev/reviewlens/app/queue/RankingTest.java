package dev.reviewlens.app.queue;

import dev.reviewlens.app.config.RankingWeights;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RankingTest {

    private final RankingWeights w = RankingWeights.defaults();

    @Test
    void cleanPrHasWeightOne() {
        Ranking.Result r = Ranking.score(new Ranking.Inputs(10, 0, 0, 50, "SUCCESS"), w);
        assertThat(r.weight()).isEqualTo(1.0);
        assertThat(r.priority()).isEqualTo(10.0);
        assertThat(r.factors()).isEmpty();
    }

    @Test
    void everyRiskFactorAddsWeightAndIsExplained() {
        Ranking.Result r = Ranking.score(new Ranking.Inputs(5, 1, 2, 962, "FAILURE"), w);
        // 1 + 3*1 + 2*2 + 1 (large diff) + 1 (CI) = 10
        assertThat(r.weight()).isEqualTo(10.0);
        assertThat(r.priority()).isEqualTo(50.0);
        assertThat(r.factors()).containsExactly(
                "1 critical AI comment unanswered", "2 high-severity AI comments unanswered", "large change (962 lines)", "tests failing");
    }

    @Test
    void negativeWaitIsTreatedAsZero() {
        assertThat(Ranking.score(new Ranking.Inputs(-1, 1, 0, 0, null), w).priority()).isZero();
    }

    @Test
    void bandsFollowWeight() {
        assertThat(QueueRepository.band(1)).isEqualTo("LOW");
        assertThat(QueueRepository.band(3)).isEqualTo("MEDIUM");
        assertThat(QueueRepository.band(7)).isEqualTo("HIGH");
    }
}
