package dev.reviewlens.plugins.reviewer.commentpattern;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.config.PluginConfigException;
import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.Severity;
import dev.reviewlens.core.port.ReviewerAdapter;
import dev.reviewlens.core.testkit.ReviewerAdapterContract;
import dev.reviewlens.core.testkit.TestSnapshots;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommentPatternReviewerTest extends ReviewerAdapterContract {

    static Map<String, Object> config() {
        Map<String, Object> severity = new LinkedHashMap<>();
        severity.put("CRITICAL", "(?i)\\bcritical\\b");
        severity.put("HIGH", "(?i)\\b(high|major)\\b");
        severity.put("LOW", "(?i)\\b(nit|minor)\\b");
        Map<String, Object> category = new LinkedHashMap<>();
        category.put("concurrency", "(?i)race|thread");
        category.put("security", "(?i)injection");
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("id", "ai-bot");
        raw.put("type", "comment-pattern");
        raw.put("match", Map.of("authors", List.of("Review-Bot[bot]")));
        raw.put("ignoreIf", "(?i)^walkthrough");
        raw.put("severity", severity);
        raw.put("category", category);
        return raw;
    }

    @Override
    protected ReviewerAdapter adapter() {
        return new CommentPatternReviewerFactory().create(new PluginConfig(config()));
    }

    @Override
    protected PullRequestSnapshot snapshotWithFindings() {
        return TestSnapshots.pr()
                .thread("1", "review-bot[bot]", "**High**: possible race on `buckets` map", "src/Filter.java", 42, false)
                .thread("2", "review-bot[bot]", "nit: rename variable", "src/Util.java", 7, true)
                .thread("3", "bob", "Looks good to me", "src/Util.java", 9, false)
                .build();
    }

    @Override
    protected PullRequestSnapshot snapshotWithoutFindings() {
        return TestSnapshots.pr()
                .thread("1", "bob", "High risk change, please add tests", "src/A.java", 1, false)
                .thread("2", "other-bot[bot]", "critical: SQL injection", "src/B.java", 2, false)
                .build();
    }

    @Test
    void classifiesSeverityCategoryAndResolution() {
        List<Finding> findings = adapter().extract(snapshotWithFindings());
        assertThat(findings).hasSize(2);

        Finding race = findings.get(0);
        assertThat(race.severity()).isEqualTo(Severity.HIGH);
        assertThat(race.category()).isEqualTo("concurrency");
        assertThat(race.summary()).isEqualTo("High: possible race on buckets map");
        assertThat(race.path()).isEqualTo("src/Filter.java");
        assertThat(race.line()).isEqualTo(42);
        assertThat(race.resolved()).isFalse();

        Finding nit = findings.get(1);
        assertThat(nit.severity()).isEqualTo(Severity.LOW);
        assertThat(nit.category()).isEqualTo("other");
        assertThat(nit.resolved()).isTrue();
    }

    @Test
    void firstMatchingSeverityRuleWins() {
        PullRequestSnapshot pr = TestSnapshots.pr()
                .thread("1", "review-bot[bot]", "Critical (was high): SQL injection", "a", 1, false).build();
        assertThat(adapter().extract(pr).get(0).severity()).isEqualTo(Severity.CRITICAL);
    }

    @Test
    void unmatchedSeverityIsUnknown() {
        PullRequestSnapshot pr = TestSnapshots.pr()
                .thread("1", "review-bot[bot]", "Consider extracting a method", "a", 1, false).build();
        assertThat(adapter().extract(pr).get(0).severity()).isEqualTo(Severity.UNKNOWN);
    }

    @Test
    void ignoreIfSkipsNonFindingComments() {
        PullRequestSnapshot pr = TestSnapshots.pr()
                .thread("1", "review-bot[bot]", "Walkthrough\nThis PR changes...", "a", 1, false).build();
        assertThat(adapter().extract(pr)).isEmpty();
    }

    @Test
    void requiresAtLeastOneAuthor() {
        Map<String, Object> raw = config();
        raw.put("match", Map.of("authors", List.of()));
        assertThatThrownBy(() -> new CommentPatternReviewerFactory().create(new PluginConfig(raw)))
                .isInstanceOf(PluginConfigException.class)
                .hasMessageContaining("'authors' must list at least one value");
    }

    @Test
    void rejectsUnknownSeverityKey() {
        Map<String, Object> raw = config();
        raw.put("severity", Map.of("BLOCKER", "x"));
        assertThatThrownBy(() -> new CommentPatternReviewerFactory().create(new PluginConfig(raw)))
                .hasMessageContaining("BLOCKER");
    }

    @Test
    void isDiscoverableThroughServiceLoader() {
        @SuppressWarnings("rawtypes")
        ServiceLoader<dev.reviewlens.core.port.PluginFactory> loader =
                ServiceLoader.load(dev.reviewlens.core.port.PluginFactory.class);
        assertThat(loader.stream().map(p -> p.get().type())).contains("comment-pattern");
    }
}
