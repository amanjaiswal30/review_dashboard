package dev.reviewlens.plugins.reviewer.command;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.model.Severity;
import dev.reviewlens.core.port.ReplayInput;
import dev.reviewlens.core.port.ReplayableReviewer;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Uses {@code sh}, so these run on Linux/macOS (CI and most laptops). */
class CommandReviewerTest {

    private final ReplayInput pr = new ReplayInput(new RepoRef("gh", "o/r"), 2, "Title", "Body",
            List.of(new ReplayInput.FileDiff("src/a.c", "modified", "@@ -1,1 +1,2 @@\n a\n+b")));

    private static ReplayableReviewer reviewer(String script, Map<String, Object> extra) {
        Map<String, Object> cfg = new LinkedHashMap<>(Map.of("id", "cmd", "type", "command-replay",
                "command", List.of("sh", "-c", script), "timeout", "5s"));
        cfg.putAll(extra);
        return new CommandReviewerFactory().create(new PluginConfig(cfg));
    }

    @Test
    void passesThePrOnStdinAndParsesFindings() {
        // echoes the path it received, proving stdin carried the PR
        List<Finding> out = reviewer("""
                path=$(cat | sed -n 's/.*"path":"\\([^"]*\\)".*/\\1/p')
                printf '{"findings":[{"path":"%s","line":2,"severity":"major","summary":"looks wrong"},{"path":"x"}]}' "$path"
                """, Map.of()).replay(pr);
        assertThat(out).singleElement().satisfies(f -> {
            assertThat(f.path()).isEqualTo("src/a.c");
            assertThat(f.line()).isEqualTo(2);
            assertThat(f.severity()).isEqualTo(Severity.HIGH);
            assertThat(f.reviewerId()).isEqualTo("cmd");
        });
    }

    @Test
    void acceptsAPlainArrayAndEnvironment() {
        List<Finding> out = reviewer("cat >/dev/null; printf '[{\"file\":\"y.c\",\"message\":\"%s\"}]' \"$TAG\"",
                Map.of("env", Map.of("TAG", "hello"))).replay(pr);
        assertThat(out).extracting(Finding::summary).containsExactly("hello");
    }

    @Test
    void reportsFailuresClearly() {
        assertThatThrownBy(() -> reviewer("echo boom >&2; exit 3", Map.of()).replay(pr)).hasMessage("exit code 3: boom");
        assertThatThrownBy(() -> reviewer("cat >/dev/null; echo nope", Map.of()).replay(pr)).hasMessageStartingWith("output is not JSON");
        assertThatThrownBy(() -> reviewer("sleep 10", Map.of("timeout", "1s")).replay(pr)).hasMessageStartingWith("timed out");
    }
}
