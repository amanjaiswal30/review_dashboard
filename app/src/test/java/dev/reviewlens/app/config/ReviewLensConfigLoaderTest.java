package dev.reviewlens.app.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewLensConfigLoaderTest {

    @TempDir
    Path dir;

    private Path write(String yaml) throws IOException {
        Path file = dir.resolve("reviewlens.yaml");
        Files.writeString(file, yaml);
        return file;
    }

    @Test
    void loadsTheExampleFileShippedWithTheRepo() {
        Path example = Path.of("..", "config", "reviewlens.example.yaml");
        ReviewLensConfig cfg = ReviewLensConfigLoader.load(example, new MockEnvironment().withProperty("SOURCE_TOKEN", "t"));
        assertThat(cfg.sources()).hasSize(1);
        assertThat(cfg.reviewers()).extracting(r -> r.type()).containsExactly("comment-pattern", "check-annotations");
        assertThat(cfg.sources().get(0).section("auth").string("token")).isEqualTo("t");
    }

    @Test
    void resolvesPlaceholdersAndKeepsListsAndOrder() throws IOException {
        Path file = write("""
                sync: { interval: 2m, backfillDays: 30 }
                sources:
                  - id: gh
                    type: github
                    auth: { type: token, token: "${TOKEN}" }
                    repos: [a/b, c/d]
                reviewers:
                  - id: bot
                    type: comment-pattern
                    match: { authors: [x] }
                    severity: { CRITICAL: crit, HIGH: high, LOW: low }
                ranking: { weightHigh: 5 }
                """);
        ReviewLensConfig cfg = ReviewLensConfigLoader.load(file, new MockEnvironment().withProperty("TOKEN", "secret"));
        assertThat(cfg.syncInterval()).isEqualTo(Duration.ofMinutes(2));
        assertThat(cfg.backfillDays()).isEqualTo(30);
        assertThat(cfg.sources().get(0).stringList("repos")).containsExactly("a/b", "c/d");
        assertThat(cfg.sources().get(0).section("auth").string("token")).isEqualTo("secret");
        assertThat(cfg.reviewers().get(0).stringMap("severity").keySet()).containsExactly("CRITICAL", "HIGH", "LOW");
        assertThat(cfg.ranking().weightHigh()).isEqualTo(5.0);
        assertThat(cfg.ranking().weightCritical()).isEqualTo(3.0);
    }

    @Test
    void readsGatesAndDigest() throws IOException {
        Path file = write("""
                sources:
                  - { id: gh, type: github, auth: { type: token, token: "x" }, repos: [a/b] }
                gates:
                  - id: gate
                    type: github-status
                    auth: { type: token, token: ${GATE_TOKEN} }
                    repos: [a/b]
                    dryRun: false
                digest: { enabled: true, slaHours: 8, notifiers: [slack] }
                """);
        ReviewLensConfig cfg = ReviewLensConfigLoader.load(file, new MockEnvironment().withProperty("GATE_TOKEN", "g"));
        assertThat(cfg.gates()).singleElement().satisfies(g -> {
            assertThat(g.type()).isEqualTo("github-status");
            assertThat(g.section("auth").string("token")).isEqualTo("g");
        });
        assertThat(cfg.digest().enabled()).isTrue();
        assertThat(cfg.digest().slaHours()).isEqualTo(8);
        assertThat(cfg.digest().cron()).isEqualTo("0 30 9 * * MON-FRI");
        assertThat(cfg.digest().notifiers()).containsExactly("slack");

        ReviewLensConfig none = ReviewLensConfigLoader.load(write("""
                sources:
                  - { id: gh, type: github, auth: { type: token, token: "x" }, repos: [a/b] }
                """), new MockEnvironment());
        assertThat(none.gates()).isEmpty();
        assertThat(none.digest().enabled()).isFalse();
    }

    @Test
    void unquotedPlaceholderInsideBracesIsAccepted() throws IOException {
        Path file = write("""
                sources:
                  - { id: gh, type: github, auth: { type: token, token: ${TOKEN} }, repos: [a/b] }
                """);
        ReviewLensConfig cfg = ReviewLensConfigLoader.load(file, new MockEnvironment().withProperty("TOKEN", "secret"));
        assertThat(cfg.sources().get(0).section("auth").string("token")).isEqualTo("secret");
    }

    @Test
    void invalidYamlGivesAHelpfulError() throws IOException {
        Path file = write("sources:\n  - { id: gh, type: github\n");
        assertThatThrownBy(() -> ReviewLensConfigLoader.load(file, new MockEnvironment()))
                .hasMessageContaining("is not valid YAML");
    }

    @Test
    void quotingLeavesQuotedValuesAndRegexesAlone() {
        String yaml = "a: { t: ${X} }\nb: \"${Y}\"\nc: [${Z}, x]\nd: \"(?i)\\\\$\\\\{\"\ne: ${W}\n";
        assertThat(ReviewLensConfigLoader.quoteBarePlaceholders(yaml))
                .isEqualTo("a: { t: \"${X}\" }\nb: \"${Y}\"\nc: [\"${Z}\", x]\nd: \"(?i)\\\\$\\\\{\"\ne: \"${W}\"\n");
    }

    @Test
    void unresolvedPlaceholderIsLeftForThePluginToReport() throws IOException {
        Path file = write("""
                sources:
                  - { id: gh, type: github, auth: { token: "${MISSING}" }, repos: [a/b] }
                """);
        ReviewLensConfig cfg = ReviewLensConfigLoader.load(file, new MockEnvironment());
        assertThat(cfg.sources().get(0).section("auth").string("token")).isEqualTo("${MISSING}");
    }

    @Test
    void rejectsDuplicateIdsMissingSourcesAndMissingFile() throws IOException {
        assertThatThrownBy(() -> ReviewLensConfigLoader.load(write("""
                sources:
                  - { id: a, type: github }
                  - { id: a, type: github }
                """), new MockEnvironment())).hasMessageContaining("duplicate id 'a'");
        assertThatThrownBy(() -> ReviewLensConfigLoader.load(write("reviewers: []\n"), new MockEnvironment()))
                .hasMessageContaining("at least one entry under 'sources'");
        assertThatThrownBy(() -> ReviewLensConfigLoader.load(dir.resolve("nope.yaml"), new MockEnvironment()))
                .hasMessageContaining("Config file not found");
    }
}
