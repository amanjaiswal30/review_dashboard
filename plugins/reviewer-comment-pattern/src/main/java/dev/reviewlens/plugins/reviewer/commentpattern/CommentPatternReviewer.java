package dev.reviewlens.plugins.reviewer.commentpattern;

import dev.reviewlens.core.model.Comment;
import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.ReviewThread;
import dev.reviewlens.core.model.Severity;
import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.ReviewerAdapter;
import dev.reviewlens.core.util.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Turns review threads opened by a configured bot into findings. Works for any AI review tool
 * that posts inline review comments: the tool is identified by its login, and severity and
 * category are read from the comment text with ordered regex rules (first match wins).
 */
public final class CommentPatternReviewer implements ReviewerAdapter {

    static final int SUMMARY_LENGTH = 160;

    private final String id;
    private final Set<String> authors;
    private final Map<Severity, Pattern> severityRules;
    private final Map<String, Pattern> categoryRules;
    private final Pattern ignoreIf;

    public CommentPatternReviewer(String id, List<String> authors, Map<Severity, Pattern> severityRules,
                                  Map<String, Pattern> categoryRules, Pattern ignoreIf) {
        this.id = id;
        this.authors = authors.stream().map(a -> a.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        this.severityRules = new LinkedHashMap<>(severityRules);
        this.categoryRules = new LinkedHashMap<>(categoryRules);
        this.ignoreIf = ignoreIf;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public List<Finding> extract(PullRequestSnapshot pr) {
        List<Finding> out = new ArrayList<>();
        for (ReviewThread thread : pr.threads()) {
            Comment first = thread.firstComment();
            if (first == null || first.author() == null || !authors.contains(first.author().toLowerCase(Locale.ROOT))) {
                continue;
            }
            String body = first.body() == null ? "" : first.body();
            if (ignoreIf != null && ignoreIf.matcher(body.strip()).find()) {
                continue;
            }
            String summary = Text.summary(body, SUMMARY_LENGTH);
            out.add(new Finding(
                    id,
                    first.externalId(),
                    thread.externalId(),
                    thread.path(),
                    thread.line(),
                    classifySeverity(body),
                    classifyCategory(body),
                    summary.isEmpty() ? "(no text)" : summary,
                    first.url() != null ? first.url() : pr.url(),
                    thread.resolved(),
                    first.createdAt()));
        }
        return List.copyOf(out);
    }

    Severity classifySeverity(String body) {
        for (Map.Entry<Severity, Pattern> rule : severityRules.entrySet()) {
            if (rule.getValue().matcher(body).find()) {
                return rule.getKey();
            }
        }
        return Severity.UNKNOWN;
    }

    String classifyCategory(String body) {
        for (Map.Entry<String, Pattern> rule : categoryRules.entrySet()) {
            if (rule.getValue().matcher(body).find()) {
                return rule.getKey();
            }
        }
        return "other";
    }

    @Override
    public HealthReport check() {
        if (severityRules.isEmpty()) {
            return HealthReport.warn("no severity rules: every finding will be UNKNOWN");
        }
        return HealthReport.ok("matches authors " + authors + " with " + severityRules.size()
                + " severity and " + categoryRules.size() + " category rules");
    }
}
