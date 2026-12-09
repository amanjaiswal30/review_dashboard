package dev.reviewlens.plugins.reviewer.checkannotations;

import dev.reviewlens.core.model.Annotation;
import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.PullRequestSnapshot;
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
 * Turns check-run annotations from configured checks into findings. Works for any tool that
 * reports through check runs (AI reviewers, linters, scanners). Annotations always describe the
 * PR's latest commit, so a finding that disappears on a new commit is treated as resolved by the
 * store; findings returned here are therefore always unresolved.
 */
public final class CheckAnnotationsReviewer implements ReviewerAdapter {

    private final String id;
    private final Set<String> checkNames;
    private final Map<String, Severity> severityByLevel;
    private final Severity defaultSeverity;
    private final Map<String, Pattern> categoryRules;

    public CheckAnnotationsReviewer(String id, List<String> checkNames, Map<String, Severity> severityByLevel,
                                    Severity defaultSeverity, Map<String, Pattern> categoryRules) {
        this.id = id;
        this.checkNames = checkNames.stream().map(n -> n.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        Map<String, Severity> levels = new LinkedHashMap<>();
        severityByLevel.forEach((k, v) -> levels.put(k.toUpperCase(Locale.ROOT), v));
        this.severityByLevel = levels;
        this.defaultSeverity = defaultSeverity;
        this.categoryRules = new LinkedHashMap<>(categoryRules);
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public List<Finding> extract(PullRequestSnapshot pr) {
        List<Finding> out = new ArrayList<>();
        for (Annotation a : pr.annotations()) {
            if (a.checkName() == null || !checkNames.contains(a.checkName().toLowerCase(Locale.ROOT))) {
                continue;
            }
            String text = (a.title() == null ? "" : a.title() + "\n") + (a.message() == null ? "" : a.message());
            String summary = Text.summary(text, 160);
            Severity severity = a.level() == null ? defaultSeverity
                    : severityByLevel.getOrDefault(a.level().toUpperCase(Locale.ROOT), defaultSeverity);
            out.add(new Finding(
                    id,
                    Text.stableId(a.checkName(), a.path(), String.valueOf(a.line()), a.title(), a.message()),
                    null,
                    a.path(),
                    a.line(),
                    severity,
                    category(text),
                    summary.isEmpty() ? "(no text)" : summary,
                    pr.url() + "/checks",
                    false,
                    pr.updatedAt()));
        }
        // Identical annotations repeated across check suites collapse to one finding.
        return out.stream().collect(Collectors.toMap(Finding::externalId, f -> f, (a, b) -> a, LinkedHashMap::new))
                .values().stream().toList();
    }

    private String category(String text) {
        for (Map.Entry<String, Pattern> rule : categoryRules.entrySet()) {
            if (rule.getValue().matcher(text).find()) {
                return rule.getKey();
            }
        }
        return "other";
    }

    @Override
    public HealthReport check() {
        return HealthReport.ok("matches checks " + checkNames + "; levels " + severityByLevel.keySet());
    }
}
