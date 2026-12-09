package dev.reviewlens.core.config;

import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Typed, read-only view over one plugin's config block (a YAML map). Every getter names the
 * plugin and key in its error message, so a bad config fails start-up with a clear reason.
 */
public final class PluginConfig {

    private final String id;
    private final String type;
    private final Map<String, Object> values;

    public PluginConfig(Map<String, ?> raw) {
        Objects.requireNonNull(raw, "config block");
        Map<String, Object> copy = new LinkedHashMap<>();
        raw.forEach((k, v) -> copy.put(String.valueOf(k), v));
        this.values = Collections.unmodifiableMap(copy);
        Object rawId = copy.get("id");
        Object rawType = copy.get("type");
        this.id = rawId == null ? "<missing id>" : String.valueOf(rawId);
        if (rawId == null || this.id.isBlank()) {
            throw new PluginConfigException(this.id, "'id' is required");
        }
        if (rawType == null || String.valueOf(rawType).isBlank()) {
            throw new PluginConfigException(this.id, "'type' is required");
        }
        this.type = String.valueOf(rawType);
    }

    private PluginConfig(String id, String type, Map<String, Object> values) {
        this.id = id;
        this.type = type;
        this.values = values;
    }

    public String id() {
        return id;
    }

    public String type() {
        return type;
    }

    public Set<String> keys() {
        return values.keySet();
    }

    public boolean has(String key) {
        return values.get(key) != null;
    }

    public String string(String key) {
        Object v = values.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            throw error("'" + key + "' is required");
        }
        return String.valueOf(v);
    }

    public String string(String key, String defaultValue) {
        Object v = values.get(key);
        return v == null ? defaultValue : String.valueOf(v);
    }

    public int integer(String key, int defaultValue) {
        Object v = values.get(key);
        if (v == null) {
            return defaultValue;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            throw error("'" + key + "' must be a whole number, got '" + v + "'");
        }
    }

    /** Accepts "90s", "5m", "1h", "2d", plain seconds, or ISO-8601 ("PT1M"). */
    public Duration duration(String key, Duration defaultValue) {
        Object v = values.get(key);
        if (v == null) {
            return defaultValue;
        }
        return parseDuration(String.valueOf(v).trim(), key);
    }

    /** A list of strings; a single scalar is accepted as a one-element list. Missing → empty list. */
    public List<String> stringList(String key) {
        Object v = values.get(key);
        if (v == null) {
            return List.of();
        }
        if (v instanceof List<?> list) {
            List<String> out = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
            return List.copyOf(out);
        }
        if (v instanceof Map<?, ?> map) {
            // Some binders turn YAML lists into {"0": a, "1": b}; accept that shape too.
            List<String> out = new ArrayList<>();
            map.values().forEach(item -> out.add(String.valueOf(item)));
            return List.copyOf(out);
        }
        return List.of(String.valueOf(v));
    }

    public List<String> requiredStringList(String key) {
        List<String> list = stringList(key);
        if (list.isEmpty()) {
            throw error("'" + key + "' must list at least one value");
        }
        return list;
    }

    /** A nested map as its own config view (sharing this plugin's id). Missing → empty. */
    public PluginConfig section(String key) {
        Object v = values.get(key);
        if (v == null) {
            return new PluginConfig(id, type, Map.of());
        }
        if (!(v instanceof Map<?, ?> map)) {
            throw error("'" + key + "' must be a map");
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        map.forEach((k, val) -> copy.put(String.valueOf(k), val));
        return new PluginConfig(id, type, Collections.unmodifiableMap(copy));
    }

    /** A nested map of string → string, keeping the file's order (order matters for "first match wins"). */
    public Map<String, String> stringMap(String key) {
        PluginConfig section = section(key);
        Map<String, String> out = new LinkedHashMap<>();
        section.values.forEach((k, v) -> {
            if (v != null) {
                out.put(k, String.valueOf(v));
            }
        });
        return Collections.unmodifiableMap(out);
    }

    /** Compile a regex from a config value, reporting the key on a bad pattern. */
    public Pattern compile(String key, String regex) {
        try {
            return Pattern.compile(regex);
        } catch (PatternSyntaxException e) {
            throw error("'" + key + "' is not a valid regex: " + e.getDescription());
        }
    }

    public PluginConfigException error(String message) {
        return new PluginConfigException(id, message);
    }

    private Duration parseDuration(String s, String key) {
        try {
            if (s.startsWith("P") || s.startsWith("p")) {
                return Duration.parse(s.toUpperCase());
            }
            char unit = Character.toLowerCase(s.charAt(s.length() - 1));
            if (Character.isDigit(unit)) {
                return Duration.ofSeconds(Long.parseLong(s));
            }
            long amount = Long.parseLong(s.substring(0, s.length() - 1).trim());
            return switch (unit) {
                case 's' -> Duration.ofSeconds(amount);
                case 'm' -> Duration.ofMinutes(amount);
                case 'h' -> Duration.ofHours(amount);
                case 'd' -> Duration.ofDays(amount);
                default -> throw error("'" + key + "' has unknown unit '" + unit + "' (use s, m, h, d)");
            };
        } catch (NumberFormatException | DateTimeParseException | StringIndexOutOfBoundsException e) {
            throw error("'" + key + "' is not a duration: '" + s + "'");
        }
    }

    @Override
    public String toString() {
        return "PluginConfig[id=" + id + ", type=" + type + ", keys=" + values.keySet() + "]";
    }
}
