package dev.reviewlens.app.eval;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Repository
public class EvalStore {

    private final JdbcClient jdbc;

    public EvalStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A past PR that a later bug fix traced back to, with the files the fix had to change. */
    public record EvalCase(long repoId, String sourceId, String repo, int prNumber, Set<String> buggyPaths,
                           List<Integer> fixNumbers, Instant lastFixMergedAt) {}

    /** Scores for one replay run (or for a live reviewer's recorded findings). Rates in percent, null when empty. */
    public record RunScore(long runId, String reviewerId, String mode, String status, Instant startedAt, Instant finishedAt,
                           int prs, int prsFailed, int files, int filesCaught, int prsCaught, long findings, long onBuggyFiles,
                           Double fileRecall, Double prRecall, Double findingsPerPr, Double onTargetShare, String error) {}

    public record CaseResult(String repo, int prNumber, String path, boolean caught, String finding) {}

    public List<EvalCase> cases(int maxPrs) {
        Map<String, EvalCase> out = new LinkedHashMap<>();
        jdbc.sql("""
                        select r.id as repo_id, r.source_id, r.full_name, fl.introducing_number, fl.path, fp.number as fix_number,
                               max(fp.merged_at) over (partition by r.id, fl.introducing_number) as last_fix
                        from fix_link fl join fix_pr fp on fp.id = fl.fix_id join repo r on r.id = fp.repo_id
                        where fl.introducing_number <> fp.number
                        order by last_fix desc nulls last, r.id, fl.introducing_number, fl.path""")
                .query(rs -> {
                    String key = rs.getLong("repo_id") + "#" + rs.getInt("introducing_number");
                    EvalCase c = out.get(key);
                    if (c == null) {
                        if (out.size() >= maxPrs) {
                            return;
                        }
                        Timestamp t = rs.getTimestamp("last_fix");
                        c = new EvalCase(rs.getLong("repo_id"), rs.getString("source_id"), rs.getString("full_name"),
                                rs.getInt("introducing_number"), new LinkedHashSet<>(), new ArrayList<>(), t == null ? null : t.toInstant());
                        out.put(key, c);
                    }
                    c.buggyPaths().add(rs.getString("path"));
                    if (!c.fixNumbers().contains(rs.getInt("fix_number"))) {
                        c.fixNumbers().add(rs.getInt("fix_number"));
                    }
                });
        return new ArrayList<>(out.values());
    }

    public long startRun(String reviewerId, int maxPrs) {
        return jdbc.sql("insert into eval_run (reviewer_id, status, max_prs) values (:r, 'RUNNING', :m) returning id")
                .param("r", reviewerId).param("m", maxPrs).query(Long.class).single();
    }

    /** Runs left RUNNING by a previous process can't finish any more. */
    public int failInterrupted() {
        return jdbc.sql("update eval_run set status = 'FAILED', finished_at = now(), error = 'interrupted by a restart' where status = 'RUNNING'")
                .update();
    }

    public void finishRun(long runId, String status, String error) {
        jdbc.sql("update eval_run set status = :s, finished_at = now(), error = :e where id = :id")
                .param("s", status).param("e", error).param("id", runId).update();
    }

    public void savePr(long runId, EvalCase c, int findings, int onBuggy, String error, Map<String, String> caughtBy) {
        jdbc.sql("""
                        insert into eval_pr (run_id, repo_id, pr_number, findings, on_buggy_files, error)
                        values (:run, :repo, :pr, :f, :b, :e) on conflict do nothing""")
                .param("run", runId).param("repo", c.repoId()).param("pr", c.prNumber())
                .param("f", findings).param("b", onBuggy).param("e", error).update();
        if (error != null) {
            return;
        }
        for (String path : c.buggyPaths()) {
            jdbc.sql("""
                            insert into eval_result (run_id, repo_id, pr_number, path, caught, finding)
                            values (:run, :repo, :pr, :path, :caught, :finding) on conflict do nothing""")
                    .param("run", runId).param("repo", c.repoId()).param("pr", c.prNumber()).param("path", path)
                    .param("caught", caughtBy.containsKey(path)).param("finding", caughtBy.get(path)).update();
        }
    }

    private static final String RUN_SCORES = """
            select er.id, er.reviewer_id, er.status, er.started_at, er.finished_at, er.error,
                   (select count(*) from eval_pr p where p.run_id = er.id) as prs,
                   (select count(*) from eval_pr p where p.run_id = er.id and p.error is not null) as prs_failed,
                   (select count(*) from eval_result x where x.run_id = er.id) as files,
                   (select count(*) from eval_result x where x.run_id = er.id and x.caught) as files_caught,
                   (select count(distinct (x.repo_id, x.pr_number)) from eval_result x where x.run_id = er.id and x.caught) as prs_caught,
                   (select coalesce(sum(p.findings), 0) from eval_pr p where p.run_id = er.id and p.error is null) as findings,
                   (select coalesce(sum(p.on_buggy_files), 0) from eval_pr p where p.run_id = er.id and p.error is null) as on_buggy
            from eval_run er""";

    public List<RunScore> runs(int limit) {
        return jdbc.sql(RUN_SCORES + " order by er.id desc limit :lim").param("lim", limit).query((rs, n) -> score(rs)).list();
    }

    public RunScore run(long id) {
        return jdbc.sql(RUN_SCORES + " where er.id = :id").param("id", id).query((rs, n) -> score(rs)).optional()
                .orElseThrow(() -> new java.util.NoSuchElementException("no eval run " + id));
    }

    public List<CaseResult> results(long runId) {
        return jdbc.sql("""
                        select r.full_name, x.pr_number, x.path, x.caught, x.finding from eval_result x join repo r on r.id = x.repo_id
                        where x.run_id = :id order by x.caught desc, r.full_name, x.pr_number, x.path""")
                .param("id", runId)
                .query((rs, n) -> new CaseResult(rs.getString(1), rs.getInt(2), rs.getString(3), rs.getBoolean(4), rs.getString(5)))
                .list();
    }

    /**
     * The same scoring applied to what live reviewers actually said at the time: for each eval case whose PR
     * the reviewer commented on at all, did it leave a finding on a buggy file? Only PRs the reviewer reviewed
     * count, so a bot installed last month isn't blamed for PRs from last year.
     */
    public List<RunScore> recorded() {
        return jdbc.sql("""
                        with cases as (
                            select distinct fp.repo_id, fl.introducing_number as pr_number, fl.path
                            from fix_link fl join fix_pr fp on fp.id = fl.fix_id where fl.introducing_number <> fp.number),
                        reviewed as (
                            select distinct f.reviewer_id, pr.repo_id, pr.number as pr_number, pr.id as pr_id
                            from finding f join pull_request pr on pr.id = f.pr_id
                            where exists (select 1 from cases c where c.repo_id = pr.repo_id and c.pr_number = pr.number)),
                        scored as (
                            select rv.reviewer_id, c.repo_id, c.pr_number, c.path,
                                   exists (select 1 from finding f where f.pr_id = rv.pr_id and f.reviewer_id = rv.reviewer_id
                                           and f.path = c.path) as caught
                            from reviewed rv join cases c on c.repo_id = rv.repo_id and c.pr_number = rv.pr_number),
                        volume as (
                            select rv.reviewer_id, count(f.id) as findings,
                                   count(f.id) filter (where exists (select 1 from cases c where c.repo_id = rv.repo_id
                                       and c.pr_number = rv.pr_number and c.path = f.path)) as on_buggy
                            from reviewed rv join finding f on f.pr_id = rv.pr_id and f.reviewer_id = rv.reviewer_id
                            group by rv.reviewer_id)
                        select s.reviewer_id, count(distinct (s.repo_id, s.pr_number)) as prs, count(*) as files,
                               count(*) filter (where s.caught) as files_caught,
                               count(distinct (s.repo_id, s.pr_number)) filter (where s.caught) as prs_caught,
                               coalesce(max(v.findings), 0) as findings, coalesce(max(v.on_buggy), 0) as on_buggy
                        from scored s left join volume v on v.reviewer_id = s.reviewer_id
                        group by s.reviewer_id order by s.reviewer_id""")
                .query((rs, n) -> build(0, rs.getString("reviewer_id"), "recorded", "DONE", null, null,
                        rs.getInt("prs"), 0, rs.getInt("files"), rs.getInt("files_caught"), rs.getInt("prs_caught"),
                        rs.getLong("findings"), rs.getLong("on_buggy"), null))
                .list();
    }

    private static RunScore score(ResultSet rs) throws SQLException {
        return build(rs.getLong("id"), rs.getString("reviewer_id"), "replay", rs.getString("status"), instant(rs, "started_at"),
                instant(rs, "finished_at"), rs.getInt("prs"), rs.getInt("prs_failed"), rs.getInt("files"),
                rs.getInt("files_caught"), rs.getInt("prs_caught"), rs.getLong("findings"), rs.getLong("on_buggy"),
                rs.getString("error"));
    }

    static RunScore build(long id, String reviewer, String mode, String status, Instant started, Instant finished, int prs,
                          int prsFailed, int files, int filesCaught, int prsCaught, long findings, long onBuggy, String error) {
        int prsOk = prs - prsFailed;
        return new RunScore(id, reviewer, mode, status, started, finished, prs, prsFailed, files, filesCaught, prsCaught,
                findings, onBuggy, pct(filesCaught, files), pct(prsCaught, prsOk),
                prsOk == 0 ? null : Math.round(10.0 * findings / prsOk) / 10.0, pct(onBuggy, findings), error);
    }

    private static Double pct(long part, long whole) {
        return whole == 0 ? null : Math.round(1000.0 * part / whole) / 10.0;
    }

    private static Instant instant(ResultSet rs, String col) throws SQLException {
        Timestamp t = rs.getTimestamp(col);
        return t == null ? null : t.toInstant();
    }
}
