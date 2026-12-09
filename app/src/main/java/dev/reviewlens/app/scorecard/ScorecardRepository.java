package dev.reviewlens.app.scorecard;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read side for outcome tracking: per-reviewer scorecards, breakdowns and example findings. */
@Repository
public class ScorecardRepository {

    static final String COUNTS = """
            count(*) filter (where f.outcome = 'OPEN')         as open_n,
            count(*) filter (where f.outcome = 'FIXED')        as fixed_n,
            count(*) filter (where f.outcome = 'DISMISSED')    as dismissed_n,
            count(*) filter (where f.outcome = 'ACKNOWLEDGED') as acknowledged_n,
            count(*) filter (where f.outcome = 'IGNORED')      as ignored_n,
            count(*) filter (where f.outcome = 'ABANDONED')    as abandoned_n,
            count(*) filter (where f.outcome = 'ESCAPED')      as escaped_n
            """;

    static final String WINDOW = "coalesce(f.created_at, f.first_seen) > now() - make_interval(days => :days)";

    private final JdbcClient jdbc;

    public ScorecardRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record ExampleFinding(long id, String reviewerId, String outcome, String severity, String category,
                                 String summary, String path, Integer line, String url, Instant outcomeAt,
                                 long prId, String repo, int prNumber, String prTitle) {}

    public List<ReviewerScore> scorecard(int days) {
        Map<String, long[]> sizes = new HashMap<>();
        jdbc.sql("""
                        select x.reviewer_id, count(*) as prs, coalesce(sum(pr.additions + pr.deletions), 0) as lines
                        from (select distinct f.reviewer_id, f.pr_id from finding f where %s) x
                        join pull_request pr on pr.id = x.pr_id
                        group by x.reviewer_id""".formatted(WINDOW))
                .param("days", days)
                .query(rs -> {
                    sizes.put(rs.getString("reviewer_id"), new long[] {rs.getLong("prs"), rs.getLong("lines")});
                });
        return jdbc.sql("select f.reviewer_id as k, " + COUNTS + " from finding f where " + WINDOW
                        + " group by f.reviewer_id order by f.reviewer_id")
                .param("days", days)
                .query((rs, n) -> {
                    OutcomeCounts c = counts(rs);
                    long[] size = sizes.getOrDefault(c.key(), new long[] {0, 0});
                    return ReviewerScore.of(c.key(), c, size[0], size[1]);
                })
                .list();
    }

    /** Counts for one reviewer grouped by {@code severity} or {@code category}. */
    public List<OutcomeCounts> breakdown(String reviewerId, String by, int days) {
        String column = switch (by) {
            case "severity" -> "f.severity";
            case "category" -> "f.category";
            default -> throw new IllegalArgumentException("'by' must be severity or category");
        };
        String order = "severity".equals(by)
                ? "case k when 'CRITICAL' then 0 when 'HIGH' then 1 when 'MEDIUM' then 2 when 'LOW' then 3 else 4 end"
                : "count(*) desc";
        return jdbc.sql("select " + column + " as k, " + COUNTS + " from finding f where f.reviewer_id = :reviewer and "
                        + WINDOW + " group by " + column + " order by " + order)
                .param("reviewer", reviewerId)
                .param("days", days)
                .query((rs, n) -> counts(rs))
                .list();
    }

    /** Most recent findings of a reviewer, optionally filtered by outcome, with their PR. */
    public List<ExampleFinding> examples(String reviewerId, String outcome, int days, int limit) {
        String filter = outcome == null || outcome.isBlank() ? "" : " and f.outcome = :outcome";
        var spec = jdbc.sql("""
                        select f.id, f.reviewer_id, f.outcome, f.severity, f.category, f.summary, f.path, f.line, f.url,
                               f.outcome_at, pr.id as pr_id, r.full_name, pr.number, pr.title
                        from finding f join pull_request pr on pr.id = f.pr_id join repo r on r.id = pr.repo_id
                        where f.reviewer_id = :reviewer and %s%s
                        order by f.outcome_at desc nulls last, f.id desc
                        limit :limit""".formatted(WINDOW, filter))
                .param("reviewer", reviewerId)
                .param("days", days)
                .param("limit", Math.max(1, Math.min(limit, 200)));
        if (!filter.isEmpty()) {
            spec = spec.param("outcome", outcome);
        }
        return spec.query((rs, n) -> new ExampleFinding(rs.getLong("id"), rs.getString("reviewer_id"),
                        rs.getString("outcome"), rs.getString("severity"), rs.getString("category"),
                        rs.getString("summary"), rs.getString("path"), (Integer) rs.getObject("line"),
                        rs.getString("url"), instant(rs, "outcome_at"), rs.getLong("pr_id"),
                        rs.getString("full_name"), rs.getInt("number"), rs.getString("title")))
                .list();
    }

    private static OutcomeCounts counts(ResultSet rs) throws SQLException {
        return OutcomeCounts.of(rs.getString("k"), rs.getLong("open_n"), rs.getLong("fixed_n"),
                rs.getLong("dismissed_n"), rs.getLong("acknowledged_n"), rs.getLong("ignored_n"),
                rs.getLong("abandoned_n"), rs.getLong("escaped_n"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime t = rs.getObject(column, OffsetDateTime.class);
        return t == null ? null : t.toInstant();
    }
}
