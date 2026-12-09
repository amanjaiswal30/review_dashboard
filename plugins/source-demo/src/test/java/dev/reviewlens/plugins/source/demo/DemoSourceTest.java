package dev.reviewlens.plugins.source.demo;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.escape.FixRules;
import dev.reviewlens.core.model.PrState;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.port.SourceConnector;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemoSourceTest {

    private static SourceConnector source() {
        return new DemoSourceFactory().create(new PluginConfig(Map.of("id", "demo", "type", "demo", "days", 90)));
    }

    @Test
    void generatesTheSameHistoryEveryTime() {
        RepoRef repo = source().repositories().get(0);
        List<String> a = source().changedSince(repo, Instant.EPOCH).map(p -> p.number() + p.title() + p.threads().size()).toList();
        List<String> b = source().changedSince(repo, Instant.EPOCH).map(p -> p.number() + p.title() + p.threads().size()).toList();
        assertThat(a).isNotEmpty().isEqualTo(b);
    }

    @Test
    void hasAMixOfStatesBotsAndFixesThatTraceBack() {
        SourceConnector s = source();
        assertThat(s.repositories()).extracting(RepoRef::fullName).containsExactly("acme/payments-service", "acme/web-app");
        RepoRef repo = s.repositories().get(0);
        List<PullRequestSnapshot> prs = s.changedSince(repo, Instant.EPOCH).toList();
        assertThat(prs).extracting(PullRequestSnapshot::state).contains(PrState.OPEN, PrState.MERGED, PrState.CLOSED);
        assertThat(prs).flatExtracting(p -> p.threads().stream().map(t -> t.firstComment().author()).toList())
                .contains(DemoData.SHARP, DemoData.CHATTY, DemoData.TRIAL);
        var fixes = s.traceFixes(repo, Instant.EPOCH, FixRules.defaults());
        assertThat(fixes).isNotEmpty().allSatisfy(f -> {
            assertThat(f.title()).startsWith("fix: ");
            int intro = f.introduced().get(0).prNumber();
            assertThat(prs).anySatisfy(p -> assertThat(p.number()).isEqualTo(intro));
            assertThat(s.replayInput(repo, intro).files()).isNotEmpty();
        });
    }

    @Test
    void validatesDays() {
        assertThatThrownBy(() -> new DemoSourceFactory().create(new PluginConfig(Map.of("id", "d", "type", "demo", "days", 3))))
                .hasMessageContaining("'days'");
    }
}
