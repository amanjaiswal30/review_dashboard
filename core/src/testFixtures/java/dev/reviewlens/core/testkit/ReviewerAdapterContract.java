package dev.reviewlens.core.testkit;

import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.ReviewerAdapter;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Contract every ReviewerAdapter must satisfy. A plugin's test class extends this and supplies
 * an adapter plus one snapshot that should produce findings and one that should not.
 */
public abstract class ReviewerAdapterContract {

    /** The adapter under test, built from a realistic config. */
    protected abstract ReviewerAdapter adapter();

    /** A PR containing output from this adapter's tool: must yield at least one finding. */
    protected abstract PullRequestSnapshot snapshotWithFindings();

    /** A PR containing only output from other tools and humans: must yield no findings. */
    protected abstract PullRequestSnapshot snapshotWithoutFindings();

    @Test
    void emptyPullRequestYieldsNoFindings() {
        assertThat(adapter().extract(TestSnapshots.empty())).isEmpty();
    }

    @Test
    void unrelatedOutputYieldsNoFindings() {
        assertThat(adapter().extract(snapshotWithoutFindings())).isEmpty();
    }

    @Test
    void ownOutputYieldsFindings() {
        assertThat(adapter().extract(snapshotWithFindings())).isNotEmpty();
    }

    @Test
    void everyFindingIsComplete() {
        ReviewerAdapter a = adapter();
        for (Finding f : a.extract(snapshotWithFindings())) {
            assertThat(f.reviewerId()).as("reviewerId").isEqualTo(a.id());
            assertThat(f.externalId()).as("externalId").isNotBlank();
            assertThat(f.severity()).as("severity").isNotNull();
            assertThat(f.summary()).as("summary").isNotBlank();
            assertThat(f.url()).as("url").isNotBlank();
            assertThat(f.category()).as("category").isNotBlank();
        }
    }

    @Test
    void externalIdsAreUniqueWithinAPullRequest() {
        List<Finding> findings = adapter().extract(snapshotWithFindings());
        Set<String> ids = new HashSet<>();
        for (Finding f : findings) {
            assertThat(ids.add(f.externalId())).as("duplicate externalId " + f.externalId()).isTrue();
        }
    }

    @Test
    void extractionIsDeterministic() {
        ReviewerAdapter a = adapter();
        PullRequestSnapshot pr = snapshotWithFindings();
        assertThat(a.extract(pr)).isEqualTo(a.extract(pr));
    }

    @Test
    void selfCheckDoesNotThrow() {
        assertThatCode(() -> {
            HealthReport report = adapter().check();
            assertThat(report).isNotNull();
        }).doesNotThrowAnyException();
    }
}
