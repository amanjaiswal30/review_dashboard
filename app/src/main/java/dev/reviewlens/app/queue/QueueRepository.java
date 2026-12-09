package dev.reviewlens.app.queue;

import dev.reviewlens.app.config.ReviewLensConfig;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static dev.reviewlens.app.queue.QueueView.FindingView;
import static dev.reviewlens.app.queue.QueueView.PrDetail;
import static dev.reviewlens.app.queue.QueueView.QueueItem;
import static dev.reviewlens.app.queue.QueueView.ReviewerStats;
import static dev.reviewlens.app.queue.QueueView.ReviewerView;
import static dev.reviewlens.app.queue.QueueView.Summary;

/** Read side: the ranked queue, PR detail and summary numbers. */
@Repository
public class QueueRepository {

    static final int SUMMARY_WINDOW_DAYS = 14;
    static final int MAX_QUEUE = 500;

    private final JdbcClient jdbc;
    private final ReviewLensConfig config;

    public QueueRepository(JdbcClient jdbc, ReviewLensConfig config) {
        this.jdbc = jdbc;
        this.config = config;
    }

    public record Filters(String source, String repo, String author, String reviewer) {}

    @Cacheable("queue")
    public List<QueueItem> queue(Filters f) {
        StringBuilder sql = new StringBuilder("""
                select pr.id, r.source_id, r.full_name, pr.number, pr.title, pr.url, pr.author,
                       pr.additions, pr.deletions, pr.ci_state, pr.ready_at, pr.created_at, pr.first_review_at,
                       extract(epoch from (coalesce(pr.first_review_at, now()) - coalesce(pr.ready_at, pr.created_at))) / 3600.0
                           as hours_waiting,
                       (select count(*) from finding x where x.pr_id = pr.id and not x.is_resolved and x.severity = 'CRITICAL') as open_critical,
                       (select count(*) from finding x where x.pr_id = pr.id and not x.is_resolved and x.severity = 'HIGH') as open_high
                from pull_request pr
                join repo r on r.id = pr.repo_id
                where pr.state = 'OPEN' and not pr.is_draft
                """);
        Map<String, Object> params = new HashMap<>();
        if (notBlank(f.source())) {
            sql.append(" and r.source_id = :source");
            params.put("source", f.source());
        }
        if (notBlank(f.repo())) {
            sql.append(" and r.full_name = :repo");
            params.put("repo", f.repo());
        }
        if (notBlank(f.author())) {
            sql.append(" and pr.author = :author");
            params.put("author", f.author());
        }
        if (notBlank(f.reviewer())) {
            sql.append(" and exists (select 1 from pr_reviewer v where v.pr_id = pr.id and v.login = :reviewer and v.requested)");
            params.put("reviewer", f.reviewer());
        }

        record Row(long id, String source, String repo, int number, String title, String url, String author,
                   int additions, int deletions, String ci, Instant readyAt, Instant firstReviewAt,
                   double hours, long critical, long high) {}

        List<Row> rows = jdbc.sql(sql.toString()).params(params).query((rs, n) -> new Row(
                rs.getLong("id"), rs.getString("source_id"), rs.getString("full_name"), rs.getInt("number"),
                rs.getString("title"), rs.getString("url"), rs.getString("author"),
                rs.getInt("additions"), rs.getInt("deletions"), rs.getString("ci_state"),
                instant(rs, "ready_at") != null ? instant(rs, "ready_at") : instant(rs, "created_at"),
                instant(rs, "first_review_at"),
                rs.getDouble("hours_waiting"), rs.getLong("open_critical"), rs.getLong("open_high"))).list();
        if (rows.isEmpty()) {
            return List.of();
        }

        List<Long> ids = rows.stream().map(Row::id).toList();
        Map<Long, Map<String, Long>> findingsByPr = new HashMap<>();
        jdbc.sql("""
                        select pr_id, reviewer_id, count(*) as n from finding
                        where pr_id in (:ids) and not is_resolved group by pr_id, reviewer_id order by reviewer_id""")
                .param("ids", ids)
                .query(rs -> {
                    findingsByPr.computeIfAbsent(rs.getLong("pr_id"), k -> new LinkedHashMap<>())
                            .put(rs.getString("reviewer_id"), rs.getLong("n"));
                });
        Map<Long, List<String>> requested = new HashMap<>();
        jdbc.sql("select pr_id, login from pr_reviewer where pr_id in (:ids) and requested order by login")
                .param("ids", ids)
                .query(rs -> {
                    requested.computeIfAbsent(rs.getLong("pr_id"), k -> new ArrayList<>()).add(rs.getString("login"));
                });

        List<QueueItem> items = new ArrayList<>(rows.size());
        for (Row r : rows) {
            Ranking.Result score = Ranking.score(
                    new Ranking.Inputs(r.hours(), r.critical(), r.high(), r.additions() + r.deletions(), r.ci()),
                    config.ranking());
            items.add(new QueueItem(r.id(), r.source(), r.repo(), r.number(), r.title(), r.url(), r.author(),
                    r.additions(), r.deletions(), r.ci(), r.readyAt(), r.firstReviewAt(),
                    round(r.hours()), round(score.weight()), round(score.priority()), band(score.weight()),
                    score.factors(), requested.getOrDefault(r.id(), List.of()),
                    findingsByPr.getOrDefault(r.id(), Map.of())));
        }
        items.sort(Comparator.comparingDouble(QueueItem::priority).reversed());
        return items.size() > MAX_QUEUE ? List.copyOf(items.subList(0, MAX_QUEUE)) : List.copyOf(items);
    }

    public Optional<PrDetail> pr(long id) {
        Optional<PrDetail> head = jdbc.sql("""
                        select pr.*, r.source_id, r.full_name from pull_request pr join repo r on r.id = pr.repo_id
                        where pr.id = :id""")
                .param("id", id)
                .query((rs, n) -> new PrDetail(rs.getLong("id"), rs.getString("source_id"), rs.getString("full_name"),
                        rs.getInt("number"), rs.getString("title"), rs.getString("url"), rs.getString("author"),
                        rs.getString("state"), rs.getBoolean("is_draft"), rs.getInt("additions"),
                        rs.getInt("deletions"), rs.getInt("changed_files"), rs.getString("ci_state"),
                        instant(rs, "created_at"), instant(rs, "ready_at"), instant(rs, "first_review_at"),
                        instant(rs, "merged_at"), List.of(), List.of()))
                .optional();
        if (head.isEmpty()) {
            return head;
        }
        List<ReviewerView> reviewers = jdbc.sql("select * from pr_reviewer where pr_id = :id order by login")
                .param("id", id)
                .query((rs, n) -> new ReviewerView(rs.getString("login"), rs.getBoolean("requested"),
                        rs.getString("state"), instant(rs, "responded_at")))
                .list();
        List<FindingView> findings = jdbc.sql("""
                        select * from finding where pr_id = :id
                        order by reviewer_id, is_resolved,
                          case severity when 'CRITICAL' then 0 when 'HIGH' then 1 when 'MEDIUM' then 2
                                        when 'LOW' then 3 else 4 end, path, line""")
                .param("id", id)
                .query((rs, n) -> new FindingView(rs.getLong("id"), rs.getString("reviewer_id"), rs.getString("severity"),
                        rs.getString("category"), rs.getString("summary"), rs.getString("path"),
                        (Integer) rs.getObject("line"), rs.getString("url"), rs.getBoolean("is_resolved"),
                        instant(rs, "created_at"), rs.getString("outcome")))
                .list();
        PrDetail h = head.get();
        return Optional.of(new PrDetail(h.id(), h.source(), h.repo(), h.number(), h.title(), h.url(), h.author(),
                h.state(), h.draft(), h.additions(), h.deletions(), h.changedFiles(), h.ciState(), h.createdAt(),
                h.readyAt(), h.firstReviewAt(), h.mergedAt(), reviewers, findings));
    }

    @Cacheable("summary")
    public Summary summary() {
        long open = jdbc.sql("select count(*) from pull_request where state = 'OPEN' and not is_draft")
                .query(Long.class).single();
        Double median = jdbc.sql("""
                        select percentile_cont(0.5) within group (
                            order by extract(epoch from first_review_at - coalesce(ready_at, created_at)) / 3600.0)
                        from pull_request
                        where first_review_at > now() - make_interval(days => :days)""")
                .param("days", SUMMARY_WINDOW_DAYS)
                .query(Double.class).optional().orElse(null);
        long mergedWithOpenHigh = jdbc.sql("""
                        select count(distinct pr.id) from pull_request pr join finding f on f.pr_id = pr.id
                        where pr.state = 'MERGED' and pr.merged_at > now() - make_interval(days => :days)
                          and not f.is_resolved and f.severity in ('CRITICAL', 'HIGH')""")
                .param("days", SUMMARY_WINDOW_DAYS)
                .query(Long.class).single();
        List<ReviewerStats> reviewers = jdbc.sql("""
                        select f.reviewer_id,
                               count(*) as findings,
                               count(*) filter (where f.severity = 'UNKNOWN') as unknown,
                               count(*) filter (where not f.is_resolved and pr.state = 'OPEN') as open,
                               count(*) filter (where not f.is_resolved and pr.state = 'MERGED'
                                                and f.severity in ('CRITICAL', 'HIGH')) as merged_open_high
                        from finding f join pull_request pr on pr.id = f.pr_id
                        where coalesce(f.created_at, f.first_seen) > now() - make_interval(days => :days)
                        group by f.reviewer_id order by f.reviewer_id""")
                .param("days", SUMMARY_WINDOW_DAYS)
                .query((rs, n) -> new ReviewerStats(rs.getString("reviewer_id"), rs.getLong("findings"),
                        rs.getLong("unknown"), rs.getLong("open"), rs.getLong("merged_open_high")))
                .list();
        return new Summary(open, median == null ? null : round(median), mergedWithOpenHigh, SUMMARY_WINDOW_DAYS, reviewers);
    }

    static String band(double weight) {
        if (weight >= 4) {
            return "HIGH";
        }
        return weight >= 2 ? "MEDIUM" : "LOW";
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime t = rs.getObject(column, OffsetDateTime.class);
        return t == null ? null : t.toInstant();
    }
}
