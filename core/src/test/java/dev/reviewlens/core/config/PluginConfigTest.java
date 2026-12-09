package dev.reviewlens.core.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PluginConfigTest {

    private static PluginConfig config(Map<String, Object> extra) {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("id", "bot-a");
        raw.put("type", "comment-pattern");
        raw.putAll(extra);
        return new PluginConfig(raw);
    }

    @Test
    void requiresIdAndType() {
        assertThatThrownBy(() -> new PluginConfig(Map.of("type", "x")))
                .isInstanceOf(PluginConfigException.class).hasMessageContaining("'id' is required");
        assertThatThrownBy(() -> new PluginConfig(Map.of("id", "a")))
                .isInstanceOf(PluginConfigException.class).hasMessageContaining("'type' is required");
    }

    @Test
    void missingRequiredStringNamesPluginAndKey() {
        assertThatThrownBy(() -> config(Map.of()).string("graphqlUrl"))
                .hasMessage("plugin 'bot-a': 'graphqlUrl' is required");
    }

    @Test
    void parsesDurations() {
        PluginConfig c = config(Map.of("a", "90s", "b", "5m", "c", "PT2H", "d", 30, "e", "1d"));
        assertThat(c.duration("a", null)).isEqualTo(Duration.ofSeconds(90));
        assertThat(c.duration("b", null)).isEqualTo(Duration.ofMinutes(5));
        assertThat(c.duration("c", null)).isEqualTo(Duration.ofHours(2));
        assertThat(c.duration("d", null)).isEqualTo(Duration.ofSeconds(30));
        assertThat(c.duration("e", null)).isEqualTo(Duration.ofDays(1));
        assertThat(c.duration("missing", Duration.ofMinutes(1))).isEqualTo(Duration.ofMinutes(1));
        assertThatThrownBy(() -> config(Map.of("x", "10y")).duration("x", null))
                .hasMessageContaining("unknown unit");
    }

    @Test
    void stringListAcceptsListScalarAndIndexedMap() {
        assertThat(config(Map.of("l", List.of("a", "b"))).stringList("l")).containsExactly("a", "b");
        assertThat(config(Map.of("l", "solo")).stringList("l")).containsExactly("solo");
        Map<String, Object> indexed = new LinkedHashMap<>();
        indexed.put("0", "x");
        indexed.put("1", "y");
        assertThat(config(Map.of("l", indexed)).stringList("l")).containsExactly("x", "y");
        assertThat(config(Map.of()).stringList("l")).isEmpty();
    }

    @Test
    void stringMapKeepsFileOrder() {
        Map<String, Object> severity = new LinkedHashMap<>();
        severity.put("CRITICAL", "crit");
        severity.put("HIGH", "high");
        severity.put("LOW", "low");
        assertThat(config(Map.of("severity", severity)).stringMap("severity").keySet())
                .containsExactly("CRITICAL", "HIGH", "LOW");
    }

    @Test
    void badRegexIsReportedWithKey() {
        assertThatThrownBy(() -> config(Map.of()).compile("severity.HIGH", "(unclosed"))
                .hasMessageContaining("'severity.HIGH' is not a valid regex");
    }
}
