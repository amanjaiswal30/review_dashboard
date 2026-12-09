package dev.reviewlens.app.plugin;

import dev.reviewlens.app.config.RankingWeights;
import dev.reviewlens.app.config.ReviewLensConfig;
import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.port.ReviewerAdapter;
import dev.reviewlens.core.port.SourceConnector;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Uses the real bundled plugins found on the test classpath through ServiceLoader. */
class PluginRegistryTest {

    private static ReviewLensConfig config(List<PluginConfig> reviewers) {
        PluginConfig source = new PluginConfig(Map.of("id", "gh", "type", "github",
                "auth", Map.of("type", "token", "token", "t"), "repos", List.of("a/b")));
        PluginConfig log = new PluginConfig(Map.of("id", "console", "type", "log"));
        return new ReviewLensConfig(Path.of("x"), Duration.ofMinutes(1), 90, List.of(source), reviewers,
                List.of(log), RankingWeights.defaults(), List.of(),
                dev.reviewlens.app.config.EscapeSettings.defaults(), List.of(),
                dev.reviewlens.app.config.DigestSettings.defaults(), List.of());
    }

    @Test
    void discoversBundledPluginTypes() {
        PluginRegistry registry = new PluginRegistry(config(List.of()));
        assertThat(registry.availableTypes(SourceConnector.class)).contains("github");
        assertThat(registry.availableTypes(ReviewerAdapter.class)).contains("comment-pattern", "check-annotations");
        assertThat(registry.sources()).extracting(SourceConnector::id).containsExactly("gh");
        assertThat(registry.notifiers()).hasSize(1);
    }

    @Test
    void addingAReviewerIsConfigOnly() {
        PluginConfig a = new PluginConfig(Map.of("id", "bot-a", "type", "comment-pattern",
                "match", Map.of("authors", List.of("a[bot]"))));
        PluginConfig b = new PluginConfig(Map.of("id", "bot-b", "type", "check-annotations",
                "match", Map.of("checkNames", List.of("B Review"))));
        PluginRegistry registry = new PluginRegistry(config(List.of(a, b)));
        assertThat(registry.reviewers()).extracting(ReviewerAdapter::id).containsExactly("bot-a", "bot-b");
    }

    @Test
    void unknownTypeListsAvailableTypes() {
        PluginConfig bad = new PluginConfig(Map.of("id", "x", "type", "gitlub"));
        assertThatThrownBy(() -> new PluginRegistry(config(List.of(bad))))
                .hasMessageContaining("unknown ReviewerAdapter type 'gitlub'")
                .hasMessageContaining("comment-pattern");
    }
}
