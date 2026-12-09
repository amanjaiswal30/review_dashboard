package dev.reviewlens.benchmark;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.escape.FixRules;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code config/benchmark.yaml}: which public repos, which bots to score, which replayable reviewers to run.
 * {@code ${VAR}} placeholders come from the environment or from {@code .env} in the working directory.
 */
record BenchmarkConfig(PluginConfig source, List<String> repos, FixRules rules, List<PluginConfig> bots,
                       List<PluginConfig> replayers, int maxReplayPrsPerRepo, Path output) {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Za-z0-9_.]+)(?::([^}]*))?}");

    static BenchmarkConfig load(Path file, Function<String, String> env) throws IOException {
        String text = Files.readString(file);
        Matcher m = PLACEHOLDER.matcher(text);
        StringBuilder b = new StringBuilder();
        while (m.find()) {
            String v = env.apply(m.group(1));
            if (v == null) {
                v = m.group(2) != null ? m.group(2) : "";
            }
            // Quote so tokens with YAML-special characters survive.
            m.appendReplacement(b, Matcher.quoteReplacement(v.replace("\\", "\\\\").replace("\"", "\\\"")));
        }
        m.appendTail(b);
        Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(b.toString());
        if (!(loaded instanceof Map<?, ?> rootRaw)) {
            throw new IllegalArgumentException(file + " is empty or not a YAML map");
        }
        @SuppressWarnings("unchecked") Map<String, Object> root = (Map<String, Object>) rootRaw;

        List<String> repos = strings(root.get("repos"));
        if (repos.isEmpty()) {
            throw new IllegalArgumentException("'repos' is empty: list public repos as owner/name");
        }
        Map<String, Object> gh = map(root.get("github"));
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("id", "github");
        source.put("type", String.valueOf(gh.getOrDefault("type", "github")));
        source.put("graphqlUrl", gh.getOrDefault("graphqlUrl", "https://api.github.com/graphql"));
        if (gh.containsKey("restUrl")) {
            source.put("restUrl", gh.get("restUrl"));
        }
        source.put("auth", Map.of("type", "token", "token", String.valueOf(gh.getOrDefault("token", ""))));
        source.put("repos", repos);
        gh.forEach((k, v) -> source.putIfAbsent(k, v)); // demo/other source options pass through

        PluginConfig fixes = new PluginConfig(withId(map(root.get("fixes")), "fixes", "fixes"));
        FixRules d = FixRules.defaults();
        String title = fixes.string("titlePattern", FixRules.DEFAULT_TITLE_PATTERN);
        List<String> labels = fixes.stringList("labels");
        FixRules rules = new FixRules(Pattern.compile(title), labels.isEmpty() ? FixRules.DEFAULT_LABELS : new java.util.HashSet<>(labels),
                fixes.integer("lookbackDays", 365), fixes.integer("maxFixPrsPerRepo", 50), fixes.integer("maxFilesPerFix", d.maxFilesPerFix()));

        Map<String, Object> replay = map(root.get("replay"));
        return new BenchmarkConfig(new PluginConfig(source), repos, rules, plugins(root.get("bots")), plugins(root.get("replayers")),
                ((Number) replay.getOrDefault("maxPrsPerRepo", 25)).intValue(),
                Path.of(String.valueOf(root.getOrDefault("output", "benchmark-results"))));
    }

    private static List<PluginConfig> plugins(Object raw) {
        List<PluginConfig> out = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                Map<String, Object> m = map(o);
                if (!m.containsKey("id") || !m.containsKey("type")) {
                    throw new IllegalArgumentException("every bot and replayer needs 'id' and 'type': " + m);
                }
                out.add(new PluginConfig(m));
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map<?, ?> m ? new LinkedHashMap<>((Map<String, Object>) m) : new LinkedHashMap<>();
    }

    private static Map<String, Object> withId(Map<String, Object> m, String id, String type) {
        m.putIfAbsent("id", id);
        m.putIfAbsent("type", type);
        return m;
    }

    private static List<String> strings(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List<?> l) {
            l.forEach(x -> out.add(String.valueOf(x).trim()));
        }
        return out;
    }

    /** Environment first, then KEY=VALUE lines from .env (quotes stripped). */
    static Function<String, String> environment(Path dotEnv) {
        Map<String, String> file = new LinkedHashMap<>();
        if (Files.isRegularFile(dotEnv)) {
            try {
                for (String line : Files.readAllLines(dotEnv)) {
                    String t = line.trim();
                    int eq = t.indexOf('=');
                    if (t.isEmpty() || t.startsWith("#") || eq < 1) {
                        continue;
                    }
                    String v = t.substring(eq + 1).trim();
                    if (v.length() >= 2 && (v.startsWith("\"") && v.endsWith("\"") || v.startsWith("'") && v.endsWith("'"))) {
                        v = v.substring(1, v.length() - 1);
                    }
                    file.put(t.substring(0, eq).trim().replaceFirst("^export\\s+", ""), v);
                }
            } catch (IOException ignored) {
                // no .env is fine
            }
        }
        return k -> System.getenv(k) != null ? System.getenv(k) : file.get(k);
    }
}
