package dev.reviewlens.app.config;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.escape.FixRules;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Loads the plug-and-play config file. Read with SnakeYAML directly (not Spring binding) so plugin
 * blocks keep their exact shape: lists stay lists and map order is preserved.
 * {@code ${NAME}} placeholders are resolved from the Spring environment (env vars, .env, -D flags).
 */
@Configuration
public class ReviewLensConfigLoader {

    @Bean
    ReviewLensConfig reviewLensConfig(@Value("${reviewlens.config}") String location, Environment env) {
        return load(Path.of(location), env);
    }

    public static ReviewLensConfig load(Path file, Environment env) {
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("Config file not found: " + file.toAbsolutePath()
                    + ". Copy config/reviewlens.example.yaml to " + file + " and edit it.");
        }
        Map<String, Object> root;
        try {
            String text = quoteBarePlaceholders(Files.readString(file));
            Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(text);
            root = loaded == null ? Map.of() : asMap(loaded, "root");
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + file + ": " + e.getMessage(), e);
        } catch (YAMLException e) {
            throw new IllegalStateException(file + " is not valid YAML. Tip: a ${VAR} placeholder inside "
                    + "{ ... } on one line must be quoted, e.g. token: \"${SOURCE_TOKEN}\". Parser said: " + e.getMessage(), e);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> resolved = (Map<String, Object>) resolve(root, env);

        Map<String, Object> sync = section(resolved, "sync");
        PluginConfig syncCfg = new PluginConfig(withIdentity(sync, "sync"));
        PluginConfig rankCfg = new PluginConfig(withIdentity(section(resolved, "ranking"), "ranking"));
        RankingWeights defaults = RankingWeights.defaults();
        RankingWeights ranking = new RankingWeights(
                number(rankCfg, "weightCritical", defaults.weightCritical()),
                number(rankCfg, "weightHigh", defaults.weightHigh()),
                rankCfg.integer("largeDiffLines", defaults.largeDiffLines()),
                number(rankCfg, "weightLargeDiff", defaults.weightLargeDiff()),
                number(rankCfg, "weightCiFailing", defaults.weightCiFailing()));

        List<PluginConfig> sources = plugins(resolved, "sources");
        if (sources.isEmpty()) {
            throw new IllegalStateException(file + ": at least one entry under 'sources' is required");
        }
        return new ReviewLensConfig(
                file,
                syncCfg.duration("interval", Duration.ofSeconds(60)),
                syncCfg.integer("backfillDays", 90),
                sources,
                plugins(resolved, "reviewers"),
                plugins(resolved, "notifiers"),
                ranking,
                new PluginConfig(withIdentity(section(resolved, "outcomes"), "outcomes")).stringList("dismissPhrases"),
                escapes(new PluginConfig(withIdentity(section(resolved, "escapes"), "escapes"))),
                plugins(resolved, "gates"),
                digest(new PluginConfig(withIdentity(section(resolved, "digest"), "digest"))),
                plugins(resolved, "replayers"));
    }

    /**
     * Wraps an unquoted {@code ${VAR}} value in double quotes so it is valid YAML even inside a one-line
     * {@code { ... }} map, where braces are syntax. Values already in quotes are left alone.
     */
    static String quoteBarePlaceholders(String yaml) {
        return BARE_PLACEHOLDER.matcher(yaml).replaceAll("$1\"$2\"");
    }

    private static final java.util.regex.Pattern BARE_PLACEHOLDER =
            java.util.regex.Pattern.compile("([:,]\\s+|\\[\\s*)(\\$\\{[A-Za-z0-9_.:-]*\\})(?=\\s*(?:[,}\\]#]|$))",
                    java.util.regex.Pattern.MULTILINE);

    static DigestSettings digest(PluginConfig c) {
        DigestSettings d = DigestSettings.defaults();
        boolean enabled = "true".equalsIgnoreCase(c.string("enabled", "false"));
        return new DigestSettings(enabled, c.string("cron", d.cron()), c.integer("slaHours", d.slaHours()),
                c.stringList("notifiers"), c.string("dashboardUrl", null));
    }

    static EscapeSettings escapes(PluginConfig c) {
        FixRules d = FixRules.defaults();
        java.util.regex.Pattern title = c.compile("titlePattern", c.string("titlePattern", FixRules.DEFAULT_TITLE_PATTERN));
        java.util.Set<String> labels = c.has("labels") ? new java.util.HashSet<>(c.stringList("labels")) : d.labels();
        FixRules rules = new FixRules(title, labels, c.integer("lookbackDays", d.lookbackDays()),
                c.integer("maxFixPrs", d.maxFixPrs()), c.integer("maxFilesPerFix", d.maxFilesPerFix()));
        boolean enabled = !"false".equalsIgnoreCase(c.string("enabled", "true"));
        return new EscapeSettings(enabled, c.duration("interval", Duration.ofHours(6)), rules);
    }

    private static List<PluginConfig> plugins(Map<String, Object> root, String key) {
        Object raw = root.get(key);
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalStateException("'" + key + "' must be a list of plugin blocks");
        }
        List<PluginConfig> out = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Object item : list) {
            PluginConfig pc = new PluginConfig(asMap(item, key + " entry"));
            if (!ids.add(pc.id())) {
                throw new IllegalStateException("duplicate id '" + pc.id() + "' under '" + key + "'");
            }
            out.add(pc);
        }
        return List.copyOf(out);
    }

    /** Recursively resolves ${...} placeholders in every string value. Unresolvable ones are left as-is. */
    static Object resolve(Object value, Environment env) {
        if (value instanceof String s) {
            return s.contains("${") ? env.resolvePlaceholders(s) : s;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> out.put(String.valueOf(k), resolve(v, env)));
            return out;
        }
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            list.forEach(v -> out.add(resolve(v, env)));
            return out;
        }
        return value;
    }

    private static Map<String, Object> section(Map<String, Object> root, String key) {
        Object v = root.get(key);
        return v == null ? Map.of() : asMap(v, key);
    }

    private static Map<String, Object> withIdentity(Map<String, Object> m, String name) {
        Map<String, Object> out = new LinkedHashMap<>(m);
        out.put("id", name);
        out.put("type", "core");
        return out;
    }

    private static double number(PluginConfig cfg, String key, double defaultValue) {
        if (!cfg.has(key)) {
            return defaultValue;
        }
        try {
            return Double.parseDouble(cfg.string(key));
        } catch (NumberFormatException e) {
            throw cfg.error("'" + key + "' must be a number");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o, String what) {
        if (!(o instanceof Map<?, ?>)) {
            throw new IllegalStateException(what + " must be a map, got: " + o);
        }
        return (Map<String, Object>) o;
    }
}
