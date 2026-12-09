package dev.reviewlens.core.escape;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * How to recognise a bug-fix PR: a title pattern and/or labels. Limits keep API cost bounded.
 *
 * @param lookbackDays    how far back to look for merged fix PRs on each run
 * @param maxFixPrs       cap on fix PRs traced per repo per run
 * @param maxFilesPerFix  cap on files blamed per fix PR
 */
public record FixRules(Pattern titlePattern, Set<String> labels, int lookbackDays, int maxFixPrs, int maxFilesPerFix) {

    public static final String DEFAULT_TITLE_PATTERN = "(?i)^\\s*\\[?(revert|fix(es|ed)?|hot\\s*fix|bug\\s*fix)\\b";
    public static final Set<String> DEFAULT_LABELS = Set.of("bug", "hotfix", "regression", "revert", "type: bug", "kind/bug");

    public FixRules {
        labels = labels.stream().map(l -> l.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    public static FixRules defaults() {
        return new FixRules(Pattern.compile(DEFAULT_TITLE_PATTERN), DEFAULT_LABELS, 30, 50, 10);
    }

    /** Why this PR counts as a fix, or null if it doesn't. */
    public String matchReason(String title, Set<String> prLabels) {
        for (String label : prLabels) {
            if (labels.contains(label.toLowerCase(Locale.ROOT))) {
                return "label:" + label;
            }
        }
        if (title != null && titlePattern.matcher(title).find()) {
            return "title";
        }
        return null;
    }
}
