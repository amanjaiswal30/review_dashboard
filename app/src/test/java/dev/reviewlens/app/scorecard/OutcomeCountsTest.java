package dev.reviewlens.app.scorecard;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OutcomeCountsTest {

    @Test
    void ratesAreOverClosedFindingsOnly() {
        // 4 fixed, 2 dismissed, 1 acknowledged, 3 ignored = 10 closed; open and abandoned excluded
        OutcomeCounts c = OutcomeCounts.of("bot", 5, 4, 2, 1, 3, 2);
        assertThat(c.total()).isEqualTo(17);
        assertThat(c.closed()).isEqualTo(10);
        assertThat(c.fixRate()).isEqualTo(40.0);
        assertThat(c.noiseRate()).isEqualTo(20.0);
        assertThat(c.ignoreRate()).isEqualTo(30.0);
        assertThat(c.acknowledgedRate()).isEqualTo(10.0);
        assertThat(c.lowSample()).isFalse();
    }

    @Test
    void noClosedFindingsMeansNoRatesNotZero() {
        OutcomeCounts c = OutcomeCounts.of("bot", 3, 0, 0, 0, 0, 0);
        assertThat(c.fixRate()).isNull();
        assertThat(c.noiseRate()).isNull();
        assertThat(c.lowSample()).isTrue();
    }

    @Test
    void ratesRoundToOneDecimal() {
        OutcomeCounts c = OutcomeCounts.of("bot", 0, 1, 2, 0, 0, 0);
        assertThat(c.fixRate()).isEqualTo(33.3);
        assertThat(c.noiseRate()).isEqualTo(66.7);
    }

    @Test
    void escapeRateIsOverFindingsNotActedOn() {
        // 2 fixed (acted on); 3 ignored + 1 dismissed + 0 acknowledged + 1 escaped = 5 not acted on
        OutcomeCounts c = OutcomeCounts.of("bot", 0, 2, 1, 0, 3, 0, 1);
        assertThat(c.closed()).isEqualTo(7);
        assertThat(c.escapeRate()).isEqualTo(20.0);
        assertThat(OutcomeCounts.of("bot", 1, 1, 0, 0, 0, 0).escapeRate()).isNull();
    }

    @Test
    void volumeIsNormalisedPerHundredChangedLines() {
        OutcomeCounts c = OutcomeCounts.of("bot", 0, 4, 0, 0, 0, 0);
        assertThat(ReviewerScore.of("bot", c, 2, 500).findingsPer100Lines()).isEqualTo(0.8);
        assertThat(ReviewerScore.of("bot", c, 0, 0).findingsPer100Lines()).isNull();
    }
}
