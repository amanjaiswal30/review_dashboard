package dev.reviewlens.core.escape;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Maps changed old-version line numbers onto blame ranges to find which PRs last touched them. */
public final class BlameMapper {

    /** One blame range of a file: lines [startLine, endLine] last changed by {@code prNumber} (null if no PR). */
    public record Range(int startLine, int endLine, Integer prNumber) {}

    private BlameMapper() {}

    /** @return PR number → how many of {@code lines} it last touched (PRs other than {@code excludePr}). */
    public static Map<Integer, Integer> linesByPr(Collection<Integer> lines, List<Range> ranges, int excludePr) {
        Map<Integer, Integer> out = new TreeMap<>();
        for (int line : lines) {
            for (Range r : ranges) {
                if (line >= r.startLine() && line <= r.endLine()) {
                    if (r.prNumber() != null && r.prNumber() != excludePr) {
                        out.merge(r.prNumber(), 1, Integer::sum);
                    }
                    break;
                }
            }
        }
        return out;
    }
}
