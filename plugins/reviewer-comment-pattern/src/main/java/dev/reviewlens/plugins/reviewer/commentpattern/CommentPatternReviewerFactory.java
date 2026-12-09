package dev.reviewlens.plugins.reviewer.commentpattern;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.model.Severity;
import dev.reviewlens.core.port.PluginFactory;
import dev.reviewlens.core.port.ReviewerAdapter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * {@code type: comment-pattern}
 *
 * <pre>
 * - id: ai-bot
 *   type: comment-pattern
 *   match: { authors: ["some-bot[bot]"] }
 *   ignoreIf: "(?i)^summary"          # optional
 *   severity: { HIGH: "(?i)high", LOW: "(?i)nit" }
 *   category: { security: "(?i)injection" }   # optional
 * </pre>
 */
public final class CommentPatternReviewerFactory implements PluginFactory<ReviewerAdapter> {

    @Override
    public String type() {
        return "comment-pattern";
    }

    @Override
    public Class<ReviewerAdapter> port() {
        return ReviewerAdapter.class;
    }

    @Override
    public ReviewerAdapter create(PluginConfig config) {
        List<String> authors = config.section("match").requiredStringList("authors");

        Map<Severity, Pattern> severity = new LinkedHashMap<>();
        config.stringMap("severity").forEach((level, regex) -> {
            Severity s;
            try {
                s = Severity.parse(level);
            } catch (IllegalArgumentException e) {
                throw config.error("severity key '" + level + "': " + e.getMessage());
            }
            severity.put(s, config.compile("severity." + level, regex));
        });

        Map<String, Pattern> category = new LinkedHashMap<>();
        config.stringMap("category").forEach((name, regex) ->
                category.put(name, config.compile("category." + name, regex)));

        Pattern ignoreIf = config.has("ignoreIf") ? config.compile("ignoreIf", config.string("ignoreIf")) : null;

        return new CommentPatternReviewer(config.id(), authors, severity, category, ignoreIf);
    }
}
