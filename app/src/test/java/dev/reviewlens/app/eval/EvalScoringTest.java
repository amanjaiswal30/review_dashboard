package dev.reviewlens.app.eval;

import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.Severity;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EvalScoringTest {

    private static Finding f(String path, Integer line, String summary) {
        return new Finding("r", summary, null, path, line, Severity.HIGH, "bug", summary, "", false, null);
    }

    private final EvalStore.EvalCase c = new EvalStore.EvalCase(1, "gh", "o/r", 10,
            new LinkedHashSet<>(List.of("src/cache.c", "src/map.c")), List.of(20), null);

    @Test
    void aFindingOnABuggyFileCatchesIt() {
        Map<String, String> caught = EvalService.score(c, List.of(
                f("b/src/cache.c", 4, "leak"), f("./src/cache.c", 9, "second"), f("README.md", 1, "typo"), f(null, null, "general")));
        assertThat(caught).containsExactly(Map.entry("src/cache.c", "line 4: leak"));
    }

    @Test
    void normalisesDiffPrefixes() {
        assertThat(EvalService.normalise(" a/x/y.c ")).isEqualTo("x/y.c");
        assertThat(EvalService.normalise("x\\y.c")).isEqualTo("x/y.c");
        assertThat(EvalService.normalise("abc/y.c")).isEqualTo("abc/y.c");
    }

    @Test
    void ratesIgnoreFailedPrsAndAreNullWhenEmpty() {
        EvalStore.RunScore s = EvalStore.build(1, "r", "replay", "DONE", null, null, 2, 1, 2, 1, 1, 3, 2, null);
        assertThat(s.fileRecall()).isEqualTo(50.0);
        assertThat(s.prRecall()).isEqualTo(100.0);
        assertThat(s.findingsPerPr()).isEqualTo(3.0);
        assertThat(s.onTargetShare()).isEqualTo(66.7);
        EvalStore.RunScore empty = EvalStore.build(2, "r", "replay", "DONE", null, null, 0, 0, 0, 0, 0, 0, 0, null);
        assertThat(empty.fileRecall()).isNull();
        assertThat(empty.prRecall()).isNull();
        assertThat(empty.findingsPerPr()).isNull();
    }
}
