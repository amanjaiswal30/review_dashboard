package dev.reviewlens.core.outcome;

import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.PrState;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.Severity;
import dev.reviewlens.core.testkit.TestSnapshots;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OutcomeClassifierTest {

    private final OutcomeClassifier classifier = new OutcomeClassifier(List.of());

    private static Finding threadFinding(String id) {
        return new Finding("bot", "c-" + id, "t-" + id, "src/File" + id + ".java", 10, Severity.HIGH, "other",
                "x", "u", false, TestSnapshots.T0);
    }

    private Outcome classify(TestSnapshots pr, String id) {
        return classifier.classify(pr.build(), threadFinding(id));
    }

    @Test
    void openThreadOnOpenPrIsOpen() {
        assertThat(classify(TestSnapshots.pr().threadFull("1", "bot[bot]", "High: bug", false, false, 0, 0), "1"))
                .isEqualTo(Outcome.OPEN);
    }

    @Test
    void outdatedThreadIsFixed() {
        assertThat(classify(TestSnapshots.pr().threadFull("1", "bot[bot]", "bug", false, true, 0, 0), "1"))
                .isEqualTo(Outcome.FIXED);
        assertThat(classify(TestSnapshots.pr().threadFull("1", "bot[bot]", "bug", true, true, 0, 0), "1"))
                .isEqualTo(Outcome.FIXED);
    }

    @Test
    void resolvedWithoutChangeIsAcknowledged() {
        assertThat(classify(TestSnapshots.pr().threadFull("1", "bot[bot]", "bug", true, false, 0, 0), "1"))
                .isEqualTo(Outcome.ACKNOWLEDGED);
    }

    @Test
    void humanDisagreementOrThumbsDownIsDismissedEvenIfCodeChanged() {
        assertThat(classify(TestSnapshots.pr().threadFull("1", "bot[bot]", "bug", true, true, 0, 0,
                "alice|This is a false positive, the lock is held by the caller."), "1"))
                .isEqualTo(Outcome.DISMISSED);
        assertThat(classify(TestSnapshots.pr().threadFull("1", "bot[bot]", "bug", false, false, 0, 1), "1"))
                .isEqualTo(Outcome.DISMISSED);
    }

    @Test
    void botRepliesAndPartialWordsDoNotDismiss() {
        assertThat(classify(TestSnapshots.pr().threadFull("1", "bot[bot]", "bug", false, false, 0, 0,
                "bot[bot]|If this is intended, ignore this comment."), "1"))
                .isEqualTo(Outcome.OPEN);
        assertThat(classify(TestSnapshots.pr().threadFull("1", "bot[bot]", "bug", false, false, 0, 0,
                "alice|Good catch, that was unintended. Fixing."), "1"))
                .isEqualTo(Outcome.OPEN);
    }

    @Test
    void thumbsUpOutweighingThumbsDownIsNotDismissed() {
        assertThat(classify(TestSnapshots.pr().threadFull("1", "bot[bot]", "bug", false, false, 2, 1), "1"))
                .isEqualTo(Outcome.OPEN);
    }

    @Test
    void prStateDecidesUntouchedFindings() {
        assertThat(classify(TestSnapshots.pr().state(PrState.MERGED).threadFull("1", "bot[bot]", "bug", false, false, 0, 0), "1"))
                .isEqualTo(Outcome.IGNORED);
        assertThat(classify(TestSnapshots.pr().state(PrState.CLOSED).threadFull("1", "bot[bot]", "bug", false, false, 0, 0), "1"))
                .isEqualTo(Outcome.ABANDONED);
    }

    @Test
    void threadlessFindingsDependOnPresenceAndPrState() {
        PullRequestSnapshot merged = TestSnapshots.pr().state(PrState.MERGED).build();
        Finding present = new Finding("check", "a1", null, "p", 1, Severity.HIGH, "other", "x", "u", false, TestSnapshots.T0);
        Finding gone = new Finding("check", "a1", null, "p", 1, Severity.HIGH, "other", "x", "u", true, TestSnapshots.T0);
        assertThat(classifier.classify(merged, present)).isEqualTo(Outcome.IGNORED);
        assertThat(classifier.classify(merged, gone)).isEqualTo(Outcome.FIXED);
        assertThat(classifier.classify(TestSnapshots.empty(), present)).isEqualTo(Outcome.OPEN);
    }

    @Test
    void customPhrasesReplaceDefaults() {
        OutcomeClassifier custom = new OutcomeClassifier(List.of("nope"));
        PullRequestSnapshot pr = TestSnapshots.pr().threadFull("1", "bot[bot]", "bug", false, false, 0, 0, "alice|nope").build();
        assertThat(custom.classify(pr, threadFinding("1"))).isEqualTo(Outcome.DISMISSED);
        PullRequestSnapshot pr2 = TestSnapshots.pr().threadFull("1", "bot[bot]", "bug", false, false, 0, 0, "alice|false positive").build();
        assertThat(custom.classify(pr2, threadFinding("1"))).isEqualTo(Outcome.OPEN);
    }
}
