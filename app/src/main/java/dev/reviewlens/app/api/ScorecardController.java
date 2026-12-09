package dev.reviewlens.app.api;

import dev.reviewlens.app.scorecard.OutcomeCounts;
import dev.reviewlens.app.scorecard.ReviewerScore;
import dev.reviewlens.app.scorecard.ScorecardRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/** What happened to each AI reviewer's findings: the scorecard, breakdowns and examples. */
@RestController
@RequestMapping("/api/reviewers")
public class ScorecardController {

    private static final Set<String> OUTCOMES = Set.of("OPEN", "FIXED", "DISMISSED", "ACKNOWLEDGED", "IGNORED", "ABANDONED", "ESCAPED");

    private final ScorecardRepository scorecards;

    public ScorecardController(ScorecardRepository scorecards) {
        this.scorecards = scorecards;
    }

    @GetMapping
    public List<ReviewerScore> scorecard(@RequestParam(defaultValue = "30") int days) {
        return scorecards.scorecard(clampDays(days));
    }

    /** Two reviewers side by side on the PRs where both left findings. */
    @GetMapping("/compare")
    public ScorecardRepository.Comparison compare(@RequestParam String a, @RequestParam String b,
                                                  @RequestParam(defaultValue = "30") int days) {
        if (a.equals(b)) {
            throw new IllegalArgumentException("pick two different reviewers");
        }
        return scorecards.compare(a, b, clampDays(days));
    }

    @GetMapping("/{id}/breakdown")
    public List<OutcomeCounts> breakdown(@PathVariable String id,
                                         @RequestParam(defaultValue = "severity") String by,
                                         @RequestParam(defaultValue = "30") int days) {
        if (!by.equals("severity") && !by.equals("category")) {
            throw new IllegalArgumentException("'by' must be severity or category");
        }
        return scorecards.breakdown(id, by, clampDays(days));
    }

    @GetMapping("/{id}/findings")
    public List<ScorecardRepository.ExampleFinding> findings(@PathVariable String id,
                                                             @RequestParam(required = false) String outcome,
                                                             @RequestParam(defaultValue = "30") int days,
                                                             @RequestParam(defaultValue = "25") int limit) {
        if (outcome != null && !outcome.isBlank() && !OUTCOMES.contains(outcome)) {
            throw new IllegalArgumentException("unknown outcome '" + outcome + "'; use one of " + OUTCOMES);
        }
        return scorecards.examples(id, outcome, clampDays(days), limit);
    }

    private static int clampDays(int days) {
        return Math.max(1, Math.min(days, 365));
    }
}
