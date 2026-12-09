package dev.reviewlens.core.escape;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class EscapeHelpersTest {

    static final String PATCH = String.join("\n",
            "@@ -10,4 +10,4 @@ class Filter {",
            " a",
            " b",
            "-c",
            "+c2",
            " d",
            "@@ -40,2 +40,4 @@",
            " x",
            "+guard();",
            "+more();",
            " w");

    @Test
    void deletedLinesAndInsertionAnchorsAreOldSideLines() {
        // line 12 ("c") was modified; the pure insertion after old line 40 anchors on 40
        assertThat(DiffLines.oldChangedLines(PATCH)).containsExactly(12, 40);
    }

    @Test
    void newFilesAndEmptyPatchesTouchNoOldLines() {
        assertThat(DiffLines.oldChangedLines("@@ -0,0 +1,3 @@\n+a\n+b\n+c")).isEmpty();
        assertThat(DiffLines.oldChangedLines(null)).isEmpty();
        assertThat(DiffLines.oldChangedLines("@@ -5 +5 @@\n-old\n+new\n\\ No newline at end of file")).containsExactly(5);
    }

    @Test
    void blameMapsLinesToPrsAndSkipsTheFixItself() {
        List<BlameMapper.Range> ranges = List.of(
                new BlameMapper.Range(1, 11, 7),
                new BlameMapper.Range(12, 20, 42),
                new BlameMapper.Range(21, 39, null),
                new BlameMapper.Range(40, 45, 99));
        assertThat(BlameMapper.linesByPr(List.of(12, 13, 40, 30), ranges, 99)).isEqualTo(Map.of(42, 2));
    }

    @Test
    void fixRulesMatchLabelsBeforeTitle() {
        FixRules rules = FixRules.defaults();
        assertThat(rules.matchReason("Add feature", Set.of("Bug"))).isEqualTo("label:Bug");
        assertThat(rules.matchReason("Revert \"Add rate limits\"", Set.of())).isEqualTo("title");
        assertThat(rules.matchReason("fix: NPE in header propagation", Set.of())).isEqualTo("title");
        assertThat(rules.matchReason("Hotfix for 3.2", Set.of())).isEqualTo("title");
        assertThat(rules.matchReason("Prefix handling for routes", Set.of())).isNull();
        assertThat(rules.matchReason("Add fixture loader", Set.of("enhancement"))).isNull();
        assertThat(rules.matchReason("[fix] typo in docs", Set.of())).isEqualTo("title");
        assertThat(rules.matchReason("fixture: add loader", Set.of())).isNull();
    }
}
