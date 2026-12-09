package dev.reviewlens.benchmark;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.model.Comment;
import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.FixTrace;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.model.ReviewThread;
import dev.reviewlens.core.outcome.Outcome;
import dev.reviewlens.core.outcome.OutcomeClassifier;
import dev.reviewlens.core.port.Plugin;
import dev.reviewlens.core.port.PluginFactory;
import dev.reviewlens.core.port.ReplayInput;
import dev.reviewlens.core.port.ReplayableReviewer;
import dev.reviewlens.core.port.ReviewerAdapter;
import dev.reviewlens.core.port.SourceConnector;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.TreeMap;

/**
 * Public benchmark of AI code reviewers on real past bugs in open-source repos.
 *
 * <pre>
 *   ./gradlew :benchmark:run --args="discover config/benchmark.yaml"   # which AI bots comment on each repo
 *   ./gradlew :benchmark:run --args="run config/benchmark.yaml"        # trace bugs, score, write the leaderboard
 *   ... add --refresh to ignore cached GitHub data
 * </pre>
 *
 * Runs without a database. Everything fetched from GitHub is cached under {@code <output>/cache}, so an interrupted
 * run resumes cheaply and re-scoring after a config change costs no API calls.
 */
public final class Benchmark {

    static final int MIN_PRS = 10;

    private final BenchmarkConfig config;
    private final SourceConnector source;
    private final boolean refresh;
    private final PrintStream out;
    private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(SerializationFeature.INDENT_OUTPUT);

    Benchmark(BenchmarkConfig config, boolean refresh, PrintStream out) {
        this.config = config;
        this.refresh = refresh;
        this.out = out;
        this.source = create(SourceConnector.class, config.source());
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2 || !List.of("discover", "run").contains(args[0])) {
            System.err.println("usage: benchmark discover|run <config.yaml> [--refresh]");
            System.exit(2);
        }
        BenchmarkConfig cfg = BenchmarkConfig.load(Path.of(args[1]), BenchmarkConfig.environment(Path.of(".env")));
        Benchmark b = new Benchmark(cfg, List.of(args).contains("--refresh"),
                new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, java.nio.charset.StandardCharsets.UTF_8));
        if ("discover".equals(args[0])) {
            b.discover(30);
        } else {
            b.run();
        }
    }

    // ------------------------------------------------------------------ discover

    /** Which bots comment on the most recent PRs of each repo, so you can pick repos (and bot logins) worth benchmarking. */
    Map<String, Map<String, Integer>> discover(int sample) throws IOException {
        Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        StringBuilder md = new StringBuilder("# Bots seen on the " + sample + " most recently updated PRs\n\n| Repository | PRs sampled | Bot | PRs it commented on |\n| --- | --- | --- | --- |\n");
        for (RepoRef repo : repos()) {
            out.println("Sampling the " + sample + " most recent PRs of " + repo.fullName() + " (about " + (sample / 10 + 1) + " API calls)…");
            List<PullRequestSnapshot> prs = source.recentPullRequests(repo, sample);
            Map<String, Integer> bots = new TreeMap<>();
            for (PullRequestSnapshot pr : prs) {
                java.util.Set<String> onThisPr = new java.util.HashSet<>();
                for (ReviewThread t : pr.threads()) {
                    for (Comment c : t.comments()) {
                        if (c.author() != null && (c.authorIsBot() || c.author().endsWith("[bot]"))) {
                            onThisPr.add(c.author());
                        }
                    }
                }
                pr.reviewers().stream().map(r -> r.login()).filter(l -> l != null && l.endsWith("[bot]")).forEach(onThisPr::add);
                onThisPr.forEach(b -> bots.merge(b, 1, Integer::sum));
            }
            result.put(repo.fullName(), bots);
            if (bots.isEmpty()) {
                md.append("| ").append(repo.fullName()).append(" | ").append(prs.size()).append(" | (none) | 0 |\n");
            }
            bots.forEach((bot, n) -> md.append("| ").append(repo.fullName()).append(" | ").append(prs.size()).append(" | `")
                    .append(bot).append("` | ").append(n).append(" |\n"));
        }
        md.append("\nAdd the AI reviewers you want to score under `bots:` (match on these logins); drop repos with no AI bot ")
                .append("unless you only want to replay reviewers on them.\n");
        write("discover.md", md.toString());
        out.println();
        out.println(md);
        return result;
    }

    // ----------------------------------------------------------------------- run

    List<Scoring.Score> run() throws IOException {
        List<ReviewerAdapter> bots = config.bots().stream().map(c -> create(ReviewerAdapter.class, c)).toList();
        List<ReplayableReviewer> replayers = config.replayers().stream().map(c -> create(ReplayableReviewer.class, c)).toList();
        if (bots.isEmpty() && replayers.isEmpty()) {
            throw new IllegalArgumentException("nothing to score: add 'bots' and/or 'replayers'");
        }
        OutcomeClassifier classifier = new OutcomeClassifier(List.of());
        List<Scoring.CaseResult> all = new ArrayList<>();
        Map<String, Integer> casesPerRepo = new LinkedHashMap<>();

        for (RepoRef repo : repos()) {
            out.println("== " + repo.fullName());
            out.println("   tracing bug fixes back to earlier PRs (a few API calls per fix; can take minutes on the first run)…");
            List<FixTrace> traces = cached(repo, "traces.json", new TypeReference<>() {},
                    () -> source.traceFixes(repo, Instant.now().minus(Duration.ofDays(config.rules().lookbackDays())), config.rules()));
            List<Scoring.Case> cases = Scoring.cases(repo.fullName(), traces);
            casesPerRepo.put(repo.fullName(), cases.size());
            out.println("   " + traces.size() + " bug fixes → " + cases.size() + " earlier PRs to test on");
            if (cases.isEmpty()) {
                continue;
            }
            List<Integer> numbers = cases.stream().map(Scoring.Case::pr).toList();
            out.println("   fetching those " + numbers.size() + " PRs and their review comments…");
            Map<Integer, PullRequestSnapshot> prs = new LinkedHashMap<>();
            cached(repo, "prs.json", new TypeReference<List<PullRequestSnapshot>>() {}, () -> source.pullRequests(repo, numbers))
                    .forEach(p -> prs.put(p.number(), p));

            for (ReviewerAdapter bot : bots) {
                for (Scoring.Case c : cases) {
                    PullRequestSnapshot pr = prs.get(c.pr());
                    if (pr == null) {
                        continue;
                    }
                    List<Finding> findings = bot.extract(pr);
                    Map<String, Outcome> outcomes = new LinkedHashMap<>();
                    findings.forEach(f -> outcomes.put(f.externalId(), classifier.classify(pr, f)));
                    all.add(Scoring.score(bot.id(), "recorded", c, findings, outcomes));
                }
            }

            List<Scoring.Case> replayCases = cases.subList(0, Math.min(cases.size(), config.maxReplayPrsPerRepo()));
            for (ReplayableReviewer r : replayers) {
                int i = 0;
                for (Scoring.Case c : replayCases) {
                    out.printf("   replaying %s on #%d (%d/%d)%n", r.id(), c.pr(), ++i, replayCases.size());
                    try {
                        ReplayInput input = cached(repo, "replay-" + c.pr() + ".json", new TypeReference<ReplayInput>() {},
                                () -> source.replayInput(repo, c.pr()));
                        if (input == null) {
                            throw new IllegalStateException("source can't provide PR diffs");
                        }
                        all.add(Scoring.score(r.id(), "replay", c, r.replay(input), Map.of()));
                    } catch (RuntimeException e) {
                        all.add(new Scoring.CaseResult(r.id(), "replay", c.repo(), c.pr(), false, 0, 0, Map.of(), 0, c.buggyFiles(),
                                String.valueOf(e.getMessage())));
                    }
                }
            }
        }

        Map<String, List<Scoring.CaseResult>> byReviewer = new LinkedHashMap<>();
        all.forEach(r -> byReviewer.computeIfAbsent(r.mode() + ":" + r.reviewer(), k -> new ArrayList<>()).add(r));
        List<Scoring.Score> scores = new ArrayList<>();
        byReviewer.forEach((k, rs) -> scores.add(Scoring.aggregate(rs.get(0).reviewer(), rs.get(0).mode(), rs)));

        String board = Report.leaderboard(scores, casesPerRepo, MIN_PRS);
        write("leaderboard.md", board);
        write("cases.csv", Report.casesCsv(all));
        write("results.json", json.writeValueAsString(Map.of("scores", scores, "cases", all, "casesPerRepo", casesPerRepo)));
        out.println();
        out.println(board);
        out.println("Written to " + config.output().toAbsolutePath());
        return scores;
    }

    // ------------------------------------------------------------------ helpers

    private List<RepoRef> repos() {
        return source.repositories();
    }

    interface Fetch<T> {
        T get();
    }

    private <T> T cached(RepoRef repo, String name, TypeReference<T> type, Fetch<T> fetch) throws IOException {
        Path file = config.output().resolve("cache").resolve(repo.fullName().replace('/', '_')).resolve(name);
        if (!refresh && Files.isRegularFile(file)) {
            return json.readValue(file.toFile(), type);
        }
        T value = fetch.get();
        Files.createDirectories(file.getParent());
        json.writeValue(file.toFile(), value);
        return value;
    }

    private void write(String name, String content) throws IOException {
        Files.createDirectories(config.output());
        Files.writeString(config.output().resolve(name), content);
    }

    @SuppressWarnings("unchecked")
    static <P extends Plugin> P create(Class<P> port, PluginConfig config) {
        for (PluginFactory<?> f : ServiceLoader.load(PluginFactory.class)) {
            if (f.port() == port && f.type().equals(config.type())) {
                return (P) f.create(config);
            }
        }
        throw new IllegalArgumentException("no " + port.getSimpleName() + " plugin of type '" + config.type() + "'");
    }
}
