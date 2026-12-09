package dev.reviewlens.app.escape;

import dev.reviewlens.core.model.FixTrace;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** Stores fix traces and marks findings that escaped. */
@Repository
public class EscapeStore {

    private final JdbcClient jdbc;

    public EscapeStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record EscapeRow(long findingId, String reviewerId, String severity, String category, String summary,
                            String findingUrl, String path, Integer line, String outcomeBefore,
                            long introducingPrId, int introducingNumber, String introducingTitle, String repo,
                            int fixNumber, String fixTitle, String fixUrl, String fixReason, Instant fixMergedAt) {}

    /** Upserts a fix PR and replaces its links. Returns the fix row id. */
    public long saveTrace(long repoId, FixTrace t) {
        long fixId = jdbc.sql("""
                        insert into fix_pr (repo_id, number, url, title, merged_at, reason, traced_at)
                        values (:repo, :number, :url, :title, :merged, :reason, now())
                        on conflict (repo_id, number) do update set url = excluded.url, title = excluded.title,
                            merged_at = excluded.merged_at, reason = excluded.reason, traced_at = now()
                        returning id""")
                .param("repo", repoId).param("number", t.number()).param("url", t.url())
                .param("title", t.title()).param("merged", ts(t.mergedAt())).param("reason", t.reason())
                .query(Long.class).single();
        jdbc.sql("delete from fix_link where fix_id = :id").param("id", fixId).update();
        for (FixTrace.IntroducedChange c : t.introduced()) {
            jdbc.sql("""
                            insert into fix_link (fix_id, introducing_number, path, lines) values (:fix, :pr, :path, :lines)
                            on conflict do nothing""")
                    .param("fix", fixId).param("pr", c.prNumber()).param("path", c.path()).param("lines", c.lines())
                    .update();
        }
        return fixId;
    }

    /**
     * Findings that were ignored, dismissed or acknowledged without a change on a PR that a later fix
     * traces back to, in the same file, become ESCAPED (with an event). Returns how many changed.
     */
    public int markEscapes(long repoId) {
        jdbc.sql("""
                        insert into finding_escape (finding_id, fix_id)
                        select f.id, fp.id
                        from fix_link l
                        join fix_pr fp on fp.id = l.fix_id
                        join pull_request pr on pr.repo_id = fp.repo_id and pr.number = l.introducing_number
                        join finding f on f.pr_id = pr.id and f.path = l.path
                        where fp.repo_id = :repo and f.outcome in ('IGNORED', 'DISMISSED', 'ACKNOWLEDGED', 'ESCAPED')
                          and (pr.merged_at is null or fp.merged_at is null or pr.merged_at <= fp.merged_at)
                        on conflict do nothing""")
                .param("repo", repoId).update();
        return jdbc.sql("""
                        with esc as (
                            update finding f set outcome = 'ESCAPED', outcome_at = now()
                            from finding_escape e
                            join fix_pr fp on fp.id = e.fix_id
                            where e.finding_id = f.id and fp.repo_id = :repo and f.outcome <> 'ESCAPED'
                            returning f.id)
                        insert into finding_event (finding_id, outcome) select distinct id, 'ESCAPED' from esc""")
                .param("repo", repoId).update();
    }

    public List<EscapeRow> escapes(int days) {
        return jdbc.sql("""
                        select f.id as finding_id, f.reviewer_id, f.severity, f.category, f.summary, f.url as finding_url,
                               f.path, f.line,
                               (select fe.outcome from finding_event fe where fe.finding_id = f.id and fe.outcome <> 'ESCAPED'
                                order by fe.id desc limit 1) as outcome_before,
                               pr.id as pr_id, pr.number as pr_number, pr.title as pr_title, r.full_name,
                               fp.number as fix_number, fp.title as fix_title, fp.url as fix_url, fp.reason, fp.merged_at
                        from finding_escape e
                        join finding f on f.id = e.finding_id
                        join pull_request pr on pr.id = f.pr_id
                        join repo r on r.id = pr.repo_id
                        join fix_pr fp on fp.id = e.fix_id
                        where fp.merged_at > now() - make_interval(days => :days)
                        order by fp.merged_at desc, f.reviewer_id, f.id""")
                .param("days", days)
                .query((rs, n) -> new EscapeRow(rs.getLong("finding_id"), rs.getString("reviewer_id"),
                        rs.getString("severity"), rs.getString("category"), rs.getString("summary"),
                        rs.getString("finding_url"), rs.getString("path"), (Integer) rs.getObject("line"),
                        rs.getString("outcome_before"), rs.getLong("pr_id"), rs.getInt("pr_number"),
                        rs.getString("pr_title"), rs.getString("full_name"), rs.getInt("fix_number"),
                        rs.getString("fix_title"), rs.getString("fix_url"), rs.getString("reason"),
                        instant(rs, "merged_at")))
                .list();
    }

    static OffsetDateTime ts(Instant i) {
        return i == null ? null : OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String c) throws SQLException {
        OffsetDateTime t = rs.getObject(c, OffsetDateTime.class);
        return t == null ? null : t.toInstant();
    }
}
