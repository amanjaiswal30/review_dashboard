package dev.reviewlens.benchmark;

import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.FixTrace;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.model.Severity;
import dev.reviewlens.core.outcome.Outcome;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ScoringTest {

    private static Finding f(String id, String path, Integer line) {
        return new Finding("bot", id, null, path, line, Severity.HIGH, "bug", "summary " + id, "", false, null);
    }

    private static FixTrace fix(int number, FixTrace.IntroducedChange... changes) {
        return new FixTrace(new RepoRef("gh", "o/r"), number, "u", "fix: x", Instant.EPOCH, "title", List.of(changes));
    }

    @Test
    void casesGroupFixesByEarlierPrAndSkipSelfReferences() {
        List<Scoring.Case> cases = Scoring.cases("o/r", List.of(
                fix(20, new FixTrace.IntroducedChange(10, "a.c", 2), new FixTrace.IntroducedChange(20, "self.c", 1)),
                fix(21, new FixTrace.IntroducedChange(10, "b.c", 1), new FixTrace.IntroducedChange(11, "a.c", 1))));
        assertThat(cases).extracting(Scoring.Case::pr).containsExactly(11, 10);
        assertThat(cases.get(1).buggyFiles()).containsExactly("a.c", "b.c");
        assertThat(cases.get(1).fixes()).containsExactly(20, 21);
    }

    @Test
    void spottedMeansAnyCommentOnABuggyFile() {
        Scoring.Case c = Scoring.cases("o/r", List.of(fix(20, new FixTrace.IntroducedChange(10, "src/a.c", 1),
                new FixTrace.IntroducedChange(10, "src/b.c", 1)))).get(0);
        Scoring.CaseResult r = Scoring.score("bot", "recorded", c,
                List.of(f("1", "b/src/a.c", 4), f("2", "src/a.c", 9), f("3", "README.md", 1)),
                Map.of("1", Outcome.IGNORED));
        assertThat(r.caught()).containsOnlyKeys("src/a.c");
        assertThat(r.onBuggyFiles()).isEqualTo(2);
        assertThat(r.caughtButNotActedOn()).isEqualTo(1);
        assertThat(r.reviewed()).isTrue();
    }

    @Test
    void recordedBotsAreOnlyScoredOnPrsTheyReviewed() {
        Scoring.Case c = Scoring.cases("o/r", List.of(fix(20, new FixTrace.IntroducedChange(10, "a.c", 1)))).get(0);
        Scoring.CaseResult silent = Scoring.score("bot", "recorded", c, List.of(), Map.of());
        Scoring.CaseResult hit = Scoring.score("bot", "recorded", c, List.of(f("1", "a.c", 1), f("2", "x.c", 1)), Map.of());
        Scoring.Score s = Scoring.aggregate("bot", "recorded", List.of(silent, hit));
        assertThat(s.prs()).isEqualTo(1);
        assertThat(s.fileRecall()).isEqualTo(100.0);
        assertThat(s.onTarget()).isEqualTo(50.0);
        assertThat(s.findingsPerPr()).isEqualTo(2.0);
    }

    @Test
    void replaysCountEvenWhenSilentAndFailuresAreSeparate() {
        Scoring.Case c = Scoring.cases("o/r", List.of(fix(20, new FixTrace.IntroducedChange(10, "a.c", 1)))).get(0);
        Scoring.CaseResult silent = Scoring.score("llm", "replay", c, List.of(), Map.of());
        Scoring.CaseResult failed = new Scoring.CaseResult("llm", "replay", "o/r", 11, false, 0, 0, Map.of(), 0, c.buggyFiles(), "timeout");
        Scoring.Score s = Scoring.aggregate("llm", "replay", List.of(silent, failed));
        assertThat(s.prs()).isEqualTo(1);
        assertThat(s.failed()).isEqualTo(1);
        assertThat(s.fileRecall()).isEqualTo(0.0);
    }
}
