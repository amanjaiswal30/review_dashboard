package dev.reviewlens.plugins.reviewer.checkannotations;

import dev.reviewlens.core.config.PluginConfig;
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

import static org.assertj.core.api.Assertions.assertThat;

class CheckAnnotationsReviewerTest extends ReviewerAdapterContract {

    private static Map<String, Object> config() {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("id", "ai-check");
        raw.put("type", "check-annotations");
        raw.put("match", Map.of("checkNames", List.of("AI Review")));
        raw.put("category", Map.of("security", "(?i)injection"));
        return raw;
    }

    @Override
    protected ReviewerAdapter adapter() {
        return new CheckAnnotationsReviewerFactory().create(new PluginConfig(config()));
    }

    @Override
    protected PullRequestSnapshot snapshotWithFindings() {
        return TestSnapshots.pr()
                .annotation("AI Review", "FAILURE", "src/Db.java", 10, "SQL injection", "User input concatenated into query")
                .annotation("AI Review", "NOTICE", "src/Db.java", 20, "Naming", "Prefer a clearer name")
                .annotation("AI Review", "NOTICE", "src/Db.java", 20, "Naming", "Prefer a clearer name")
                .annotation("Unit tests", "FAILURE", "src/X.java", 1, "Test failed", "boom")
                .build();
    }

    @Override
    protected PullRequestSnapshot snapshotWithoutFindings() {
        return TestSnapshots.pr()
                .annotation("Unit tests", "FAILURE", "src/X.java", 1, "Test failed", "boom")
                .thread("1", "ai-review[bot]", "High: something", "a", 1, false)
                .build();
    }

    @Test
    void mapsLevelsToSeverityAndDeduplicates() {
        List<Finding> findings = adapter().extract(snapshotWithFindings());
        assertThat(findings).hasSize(2);
        assertThat(findings.get(0).severity()).isEqualTo(Severity.HIGH);
        assertThat(findings.get(0).category()).isEqualTo("security");
        assertThat(findings.get(0).summary()).isEqualTo("SQL injection");
        assertThat(findings.get(1).severity()).isEqualTo(Severity.LOW);
        assertThat(findings).allMatch(f -> !f.resolved());
    }

    @Test
    void customLevelMappingOverridesDefaults() {
        Map<String, Object> raw = config();
        raw.put("severityFromLevel", Map.of("NOTICE", "MEDIUM"));
        raw.put("defaultSeverity", "LOW");
        ReviewerAdapter a = new CheckAnnotationsReviewerFactory().create(new PluginConfig(raw));
        List<Finding> findings = a.extract(snapshotWithFindings());
        assertThat(findings.get(0).severity()).isEqualTo(Severity.LOW);    // FAILURE not mapped → default
        assertThat(findings.get(1).severity()).isEqualTo(Severity.MEDIUM);
    }
}
