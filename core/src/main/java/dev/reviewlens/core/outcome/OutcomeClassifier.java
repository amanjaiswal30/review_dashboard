package dev.reviewlens.core.outcome;

import dev.reviewlens.core.model.Comment;
import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.PrState;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.ReviewThread;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Decides the {@link Outcome} of a finding from the PR's current state. Pure and vendor-neutral:
 * it only looks at the normalised snapshot, so it works the same for every AI reviewer.
 *
 * <p>Precedence for thread-based findings: explicit human rejection (DISMISSED) beats a code change
 * (FIXED), which beats a plain resolve (ACKNOWLEDGED); otherwise the PR state decides
 * (merged → IGNORED, closed → ABANDONED, open → OPEN).
 */
public final class OutcomeClassifier {

    public static final List<String> DEFAULT_DISMISS_PHRASES = List.of(
            "false positive", "not applicable", "not relevant", "won't fix", "won\u2019t fix", "wont fix", "will not fix",
            "not an issue", "not a bug", "by design", "intended", "intentional", "disagree",
            "not needed", "unnecessary", "ignore this", "n/a");

    private final Pattern dismissPattern;

    public OutcomeClassifier(List<String> dismissPhrases) {
        List<String> phrases = dismissPhrases == null || dismissPhrases.isEmpty() ? DEFAULT_DISMISS_PHRASES : dismissPhrases;
        String alternation = phrases.stream()
                .map(p -> p.trim().toLowerCase(Locale.ROOT))
                .filter(p -> !p.isEmpty())
                .map(Pattern::quote)
                .collect(Collectors.joining("|"));
        this.dismissPattern = Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + alternation + ")(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    public Outcome classify(PullRequestSnapshot pr, Finding finding) {
        ReviewThread thread = finding.threadId() == null ? null : findThread(pr, finding.threadId());
        if (thread != null) {
            if (dismissed(thread)) {
                return Outcome.DISMISSED;
            }
            if (thread.outdated()) {
                return Outcome.FIXED;
            }
            if (thread.resolved()) {
                return Outcome.ACKNOWLEDGED;
            }
        } else if (finding.resolved()) {
            // Threadless findings (e.g. annotations) only count as resolved when they disappear.
            return Outcome.FIXED;
        }
        if (pr.state() == PrState.MERGED) {
            return Outcome.IGNORED;
        }
        if (pr.state() == PrState.CLOSED) {
            return Outcome.ABANDONED;
        }
        return Outcome.OPEN;
    }

    /** A thumbs-down on the finding, or a human reply that uses a dismissal phrase. */
    boolean dismissed(ReviewThread thread) {
        Comment first = thread.firstComment();
        if (first == null) {
            return false;
        }
        if (first.thumbsDown() > 0 && first.thumbsDown() > first.thumbsUp()) {
            return true;
        }
        for (Comment reply : thread.replies()) {
            boolean fromReviewerBot = reply.authorIsBot()
                    || (reply.author() != null && reply.author().equalsIgnoreCase(first.author()));
            if (!fromReviewerBot && reply.body() != null && dismissPattern.matcher(reply.body()).find()) {
                return true;
            }
        }
        return false;
    }

    private static ReviewThread findThread(PullRequestSnapshot pr, String threadId) {
        for (ReviewThread t : pr.threads()) {
            if (threadId.equals(t.externalId())) {
                return t;
            }
        }
        return null;
    }
}
