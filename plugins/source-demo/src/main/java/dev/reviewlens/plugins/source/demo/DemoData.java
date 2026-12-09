package dev.reviewlens.plugins.source.demo;

import dev.reviewlens.core.model.CiState;
import dev.reviewlens.core.model.Comment;
import dev.reviewlens.core.model.FixTrace;
import dev.reviewlens.core.model.PrState;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.model.ReviewThread;
import dev.reviewlens.core.model.ReviewerStatus;
import dev.reviewlens.core.port.ReplayInput;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Synthetic but realistic history for one repository, generated deterministically from a seed.
 * Three AI reviewers with different track records comment on every PR:
 * <ul>
 *   <li>{@code sharp-ai[bot]}: few comments, mostly acted on</li>
 *   <li>{@code chatty-ai[bot]}: many comments, mostly nits that get dismissed or ignored</li>
 *   <li>{@code trial-ai[bot]}: installed recently, so only a few weeks of data</li>
 * </ul>
 * Some merged PRs later get a bug fix that touches a file a bot had flagged and been ignored on,
 * which is what escape detection and replay evaluation look for.
 */
final class DemoData {

    static final String SHARP = "sharp-ai[bot]";
    static final String CHATTY = "chatty-ai[bot]";
    static final String TRIAL = "trial-ai[bot]";

    private static final String[] PEOPLE = {"priya", "rahul", "sara", "li", "tom", "alex", "meera", "jon"};
    private static final String[] SEVERITIES = {"Critical", "High", "Medium", "Low"};

    private record Profile(String login, int minFindings, int maxFindings, double[] severityWeights,
                           double fixed, double dismissed, double acknowledged, int installedDaysAgo) {}

    private static final List<Profile> BOTS = List.of(
            new Profile(SHARP, 0, 3, new double[]{0.10, 0.35, 0.40, 0.15}, 0.48, 0.07, 0.12, 10_000),
            new Profile(CHATTY, 1, 5, new double[]{0.02, 0.10, 0.33, 0.55}, 0.11, 0.30, 0.08, 10_000),
            new Profile(TRIAL, 0, 3, new double[]{0.08, 0.30, 0.42, 0.20}, 0.36, 0.12, 0.12, 30));

    private static final Map<String, String[]> TEMPLATES = Map.of(
            "correctness", new String[]{
                    "Possible null dereference: `%s` can be null when the lookup misses.",
                    "Off-by-one: the loop bound skips the last element of `%s`.",
                    "This swallows the exception from `%s`, so the caller never sees the failure."},
            "concurrency", new String[]{
                    "Race condition: `%s` is read and written from two threads without a lock.",
                    "Check-then-act on `%s` is not atomic; two requests can both pass the check."},
            "security", new String[]{
                    "Possible injection: `%s` is concatenated into the query instead of bound as a parameter.",
                    "The token in `%s` is logged; this leaks a credential into the logs."},
            "performance", new String[]{
                    "N+1 query: `%s` is fetched inside the loop.",
                    "`%s` allocates on every call; consider reusing it."},
            "style", new String[]{
                    "Nitpick: consider renaming `%s` for clarity.",
                    "Minor: `%s` could be extracted into a helper.",
                    "Nit: missing Javadoc on `%s`."});

    private static final String[] DISMISS_REPLIES = {
            "False positive: this is validated upstream.", "Not an issue here, the value is never null at this point.",
            "Intentional, see the design doc.", "Won't fix, out of scope for this PR."};
    private static final String[] ACK_REPLIES = {
            "Good catch, will handle in a follow-up.", "Makes sense, tracking it in the backlog.", "Noted, thanks."};

    private final RepoRef repo;
    private final String[] files;
    private final String[] symbols;
    private final Map<Integer, PullRequestSnapshot> prs = new LinkedHashMap<>();
    private final Map<Integer, Set<String>> prFiles = new LinkedHashMap<>();
    private final List<FixTrace> fixes = new ArrayList<>();
    private final Map<Integer, Set<String>> laterFixed = new LinkedHashMap<>();

    DemoData(RepoRef repo, String[] files, String[] symbols, Instant now, int days, int prsPerWeek, long seed) {
        this.repo = repo;
        this.files = files;
        this.symbols = symbols;
        Random rnd = new Random(seed ^ repo.fullName().hashCode());
        Instant start = now.minus(Duration.ofDays(days));
        int count = Math.max(10, days * prsPerWeek / 7);
        List<Instant> created = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            created.add(start.plusSeconds((long) (rnd.nextDouble() * Duration.ofDays(days).toSeconds())).truncatedTo(ChronoUnit.MINUTES));
        }
        created.sort(Comparator.naturalOrder());
        int number = 100;
        for (Instant c : created) {
            build(rnd, number++, c, now, null);
        }
        // Bug fixes: each points back to an earlier merged PR and a file a bot had flagged (or not).
        int fixCount = Math.max(3, count / 9);
        List<Integer> merged = prs.values().stream()
                .filter(p -> p.state() == PrState.MERGED && p.mergedAt().isBefore(now.minus(Duration.ofDays(4))))
                .map(PullRequestSnapshot::number).toList();
        for (int i = 0; i < fixCount && !merged.isEmpty(); i++) {
            PullRequestSnapshot intro = prs.get(merged.get(rnd.nextInt(merged.size())));
            String path = pickBuggyFile(rnd, intro);
            Instant at = intro.mergedAt().plus(Duration.ofHours(24 + rnd.nextInt(24 * 25)));
            if (at.isAfter(now.minus(Duration.ofHours(6)))) {
                continue;
            }
            int fixNumber = number++;
            String title = "fix: " + describe(path) + " (regression from #" + intro.number() + ")";
            PullRequestSnapshot fixPr = build(rnd, fixNumber, at.minus(Duration.ofHours(3)), now, title);
            fixes.add(new FixTrace(repo, fixNumber, fixPr.url(), title, fixPr.mergedAt() == null ? at : fixPr.mergedAt(), "title",
                    List.of(new FixTrace.IntroducedChange(intro.number(), path, 1 + rnd.nextInt(6)))));
            laterFixed.computeIfAbsent(intro.number(), k -> new LinkedHashSet<>()).add(path);
        }
    }

    /** Prefer files where a bot left a finding nobody fixed: that's what makes escapes interesting. */
    private String pickBuggyFile(Random rnd, PullRequestSnapshot pr) {
        List<String> sharp = new ArrayList<>();
        List<String> other = new ArrayList<>();
        for (ReviewThread t : pr.threads()) {
            if (t.outdated()) {
                continue;
            }
            (t.firstComment().author().equals(SHARP) ? sharp : other).add(t.path());
        }
        double r = rnd.nextDouble();
        if (r < 0.65 && !sharp.isEmpty()) {
            return sharp.get(rnd.nextInt(sharp.size()));
        }
        if (r < 0.80 && !other.isEmpty()) {
            return other.get(rnd.nextInt(other.size()));
        }
        List<String> touched = new ArrayList<>(prFiles.get(pr.number()));
        return touched.get(rnd.nextInt(touched.size()));
    }

    private PullRequestSnapshot build(Random rnd, int number, Instant created, Instant now, String fixTitle) {
        String author = PEOPLE[rnd.nextInt(PEOPLE.length)];
        double ageDays = Duration.between(created, now).toHours() / 24.0;
        PrState state;
        double s = rnd.nextDouble();
        if (fixTitle != null) {
            state = PrState.MERGED;
        } else if (ageDays < 4) {
            state = s < 0.65 ? PrState.OPEN : PrState.MERGED;
        } else {
            state = s < 0.86 ? PrState.MERGED : s < 0.93 ? PrState.CLOSED : PrState.OPEN;
        }
        Instant end = created.plus(Duration.ofHours(3 + rnd.nextInt(90)));
        if (end.isAfter(now)) {
            end = now.minus(Duration.ofMinutes(10));
            if (state != PrState.OPEN && end.isBefore(created)) {
                state = PrState.OPEN;
            }
        }
        boolean draft = state == PrState.OPEN && rnd.nextDouble() < 0.06;

        Set<String> touched = new LinkedHashSet<>();
        int nFiles = fixTitle != null ? 1 : 1 + rnd.nextInt(4);
        while (touched.size() < nFiles) {
            touched.add(files[rnd.nextInt(files.length)]);
        }
        prFiles.put(number, touched);
        List<String> touchedList = new ArrayList<>(touched);

        // Human review: most PRs get one; some open ones wait.
        List<ReviewerStatus> reviewers = new ArrayList<>();
        String reviewer = PEOPLE[(List.of(PEOPLE).indexOf(author) + 1 + rnd.nextInt(PEOPLE.length - 1)) % PEOPLE.length];
        Instant firstReview = created.plus(Duration.ofMinutes(30 + (long) (Math.pow(rnd.nextDouble(), 2) * 60 * 50)));
        boolean waiting = state == PrState.OPEN && rnd.nextDouble() < 0.45;
        if (waiting || firstReview.isAfter(now)) {
            reviewers.add(new ReviewerStatus(reviewer, true, "PENDING", null));
        } else {
            reviewers.add(new ReviewerStatus(reviewer, true, state == PrState.CLOSED ? "COMMENTED" : "APPROVED", firstReview));
        }

        List<ReviewThread> threads = new ArrayList<>();
        int t = 0;
        for (Profile bot : BOTS) {
            if (ageDays > bot.installedDaysAgo()) {
                continue;
            }
            int n = bot.minFindings() + rnd.nextInt(bot.maxFindings() - bot.minFindings() + 1);
            if (fixTitle != null) {
                n = Math.min(n, 1);
            }
            for (int i = 0; i < n; i++) {
                threads.add(finding(rnd, bot, number, t++, touchedList, created, state, author));
            }
        }
        int additions = 5 + (int) (Math.pow(rnd.nextDouble(), 2) * 600);
        CiState ci = state == PrState.OPEN && rnd.nextDouble() < 0.15 ? CiState.FAILURE
                : state == PrState.OPEN && rnd.nextDouble() < 0.1 ? CiState.PENDING : CiState.SUCCESS;
        String title = fixTitle != null ? fixTitle : titleFor(rnd, touchedList.get(0));
        Instant mergedAt = state == PrState.MERGED ? end : null;
        Instant closedAt = state == PrState.OPEN ? null : end;
        Instant updated = state == PrState.OPEN ? created.plus(Duration.ofHours(1 + rnd.nextInt(24))) : end;
        if (updated.isAfter(now)) {
            updated = now.minus(Duration.ofMinutes(5));
        }
        PullRequestSnapshot pr = new PullRequestSnapshot(repo, "demo-" + repo.fullName() + "-" + number, number, title,
                "https://example.invalid/" + repo.fullName() + "/pull/" + number, author, state, draft, created, null,
                updated, mergedAt, closedAt, additions, rnd.nextInt(additions / 2 + 1), touched.size(), ci, reviewers,
                threads, List.of(), sha(number));
        prs.put(number, pr);
        return pr;
    }

    private ReviewThread finding(Random rnd, Profile bot, int pr, int index, List<String> paths, Instant created,
                                 PrState state, String author) {
        String severity = SEVERITIES[weighted(rnd, bot.severityWeights())];
        String category = severity.equals("Low") || (bot.login().equals(CHATTY) && rnd.nextDouble() < 0.5) ? "style"
                : List.of("correctness", "correctness", "concurrency", "security", "performance").get(rnd.nextInt(5));
        String[] options = TEMPLATES.get(category);
        String text = String.format(options[rnd.nextInt(options.length)], symbols[rnd.nextInt(symbols.length)]);
        String body = "**" + severity + "** · " + text;
        String path = paths.get(rnd.nextInt(paths.size()));
        int line = 10 + rnd.nextInt(300);
        Instant at = created.plus(Duration.ofMinutes(3 + rnd.nextInt(20)));
        String id = "t-" + repo.fullName() + "-" + pr + "-" + index;
        List<Comment> comments = new ArrayList<>();
        comments.add(new Comment(id + "-c0", bot.login(), true, body, "https://example.invalid/" + id, at));

        // What people did about it. Severe findings get acted on more often.
        double boost = severity.equals("Critical") || severity.equals("High") ? 1.25 : severity.equals("Low") ? 0.7 : 1.0;
        double r = rnd.nextDouble();
        boolean outdated = false;
        boolean resolved = false;
        if (state == PrState.OPEN && rnd.nextDouble() < 0.5) {
            // still in progress
        } else if (r < bot.fixed() * boost) {
            outdated = true;
            resolved = rnd.nextBoolean();
        } else if (r < bot.fixed() * boost + bot.dismissed()) {
            comments.add(new Comment(id + "-c1", author, false, DISMISS_REPLIES[rnd.nextInt(DISMISS_REPLIES.length)],
                    "https://example.invalid/" + id, at.plus(Duration.ofHours(2))));
            resolved = true;
        } else if (r < bot.fixed() * boost + bot.dismissed() + bot.acknowledged()) {
            comments.add(new Comment(id + "-c1", author, false, ACK_REPLIES[rnd.nextInt(ACK_REPLIES.length)],
                    "https://example.invalid/" + id, at.plus(Duration.ofHours(2))));
            resolved = true;
        }
        return new ReviewThread(id, path, line, resolved, outdated, comments);
    }

    private static int weighted(Random rnd, double[] w) {
        double r = rnd.nextDouble();
        double acc = 0;
        for (int i = 0; i < w.length; i++) {
            acc += w[i];
            if (r < acc) {
                return i;
            }
        }
        return w.length - 1;
    }

    private static String titleFor(Random rnd, String path) {
        String[] verbs = {"Add", "Refactor", "Speed up", "Handle errors in", "Clean up", "Support retries in", "Extend"};
        return verbs[rnd.nextInt(verbs.length)] + " " + describe(path);
    }

    private static String describe(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.indexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String sha(int number) {
        return String.format("%040x", (long) number * 2654435761L);
    }

    /** A plausible diff for a PR, with an occasional risky-looking line (what rule-based reviewers latch on to). */
    ReplayInput replayInput(int number) {
        PullRequestSnapshot pr = prs.get(number);
        if (pr == null) {
            return null;
        }
        Random rnd = new Random(number * 31L + repo.fullName().hashCode());
        List<ReplayInput.FileDiff> diffs = new ArrayList<>();
        for (String path : prFiles.get(number)) {
            boolean java = path.endsWith(".java");
            List<String> lines = new ArrayList<>();
            int startLine = 20 + rnd.nextInt(200);
            int n = 4 + rnd.nextInt(10);
            for (int i = 0; i < n; i++) {
                lines.add("+" + filler(rnd, java));
            }
            double risky = 0.3; // regex rules have no idea which change is the bug: the baseline should look like chance
            if (rnd.nextDouble() < risky) {
                String[] risks = java
                        ? new String[]{"        } catch (Exception e) {", "        if (account == null) return;", "        // TODO handle partial refunds"}
                        : new String[]{"  if (session == null) return;", "  // TODO: retry on 429", "  } catch (err) { /* ignore */ }"};
                lines.add(rnd.nextInt(lines.size()), "+" + risks[rnd.nextInt(risks.length)]);
            }
            diffs.add(new ReplayInput.FileDiff(path, "modified",
                    "@@ -" + startLine + ",2 +" + startLine + "," + (lines.size() + 2) + " @@\n " + (java ? "    {" : "  {") + "\n"
                            + String.join("\n", lines) + "\n " + (java ? "    }" : "  }")));
        }
        return new ReplayInput(repo, number, pr.title(), "Synthetic demo PR.", diffs);
    }

    private String filler(Random rnd, boolean java) {
        String sym = symbols[rnd.nextInt(symbols.length)];
        String[] j = {"        var %s = load(id);", "        log.debug(\"%s ready\");", "        result.add(%s);",
                "        return %s.map(this::toDto);", "        %s.validate();"};
        String[] ts = {"  const %s = await load(id);", "  setState(%s);", "  return %s.map(toView);", "  %s.validate();"};
        String[] pool = java ? j : ts;
        return String.format(pool[rnd.nextInt(pool.length)], sym);
    }

    RepoRef repo() {
        return repo;
    }

    List<PullRequestSnapshot> prs() {
        return new ArrayList<>(prs.values());
    }

    List<FixTrace> fixes() {
        return fixes;
    }
}
