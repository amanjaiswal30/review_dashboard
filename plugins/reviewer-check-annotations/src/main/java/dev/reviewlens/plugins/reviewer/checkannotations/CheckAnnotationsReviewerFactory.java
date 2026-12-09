package dev.reviewlens.plugins.reviewer.checkannotations;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.model.Severity;
import dev.reviewlens.core.port.PluginFactory;
import dev.reviewlens.core.port.ReviewerAdapter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * {@code type: check-annotations}
 *
 * <pre>
 * - id: ai-check
 *   type: check-annotations
 *   match: { checkNames: ["Some AI Review"] }
 *   severityFromLevel: { FAILURE: HIGH, WARNING: MEDIUM, NOTICE: LOW }   # optional, these are the defaults
 *   defaultSeverity: MEDIUM                                             # optional
 *   category: { security: "(?i)injection" }                             # optional
 * </pre>
 */
public final class CheckAnnotationsReviewerFactory implements PluginFactory<ReviewerAdapter> {

    @Override
    public String type() {
        return "check-annotations";
    }

    @Override
    public Class<ReviewerAdapter> port() {
        return ReviewerAdapter.class;
    }

    @Override
    public ReviewerAdapter create(PluginConfig config) {
        List<String> checkNames = config.section("match").requiredStringList("checkNames");

        Map<String, Severity> levels = new LinkedHashMap<>();
        Map<String, String> configured = config.stringMap("severityFromLevel");
        if (configured.isEmpty()) {
            levels.put("FAILURE", Severity.HIGH);
            levels.put("WARNING", Severity.MEDIUM);
            levels.put("NOTICE", Severity.LOW);
        } else {
            configured.forEach((level, sev) -> levels.put(level, parse(config, "severityFromLevel." + level, sev)));
        }
        Severity defaultSeverity = parse(config, "defaultSeverity", config.string("defaultSeverity", "MEDIUM"));

        Map<String, Pattern> category = new LinkedHashMap<>();
        config.stringMap("category").forEach((name, regex) ->
                category.put(name, config.compile("category." + name, regex)));

        return new CheckAnnotationsReviewer(config.id(), checkNames, levels, defaultSeverity, category);
    }

    private static Severity parse(PluginConfig config, String key, String value) {
        try {
            return Severity.parse(value);
        } catch (IllegalArgumentException e) {
            throw config.error("'" + key + "': " + e.getMessage());
        }
    }
}
