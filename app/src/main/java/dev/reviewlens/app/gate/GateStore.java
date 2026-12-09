package dev.reviewlens.app.gate;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class GateStore {

    private final JdbcClient jdbc;

    public GateStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record OpenPr(long id, int number, String headSha, String repo) {}

    public record Stored(String gateId, long prId, String headSha, String state, String description, Instant decidedAt,
                         boolean published, String error) {}

    public List<OpenPr> openPrs(long repoId) {
        return jdbc.sql("""
                        select pr.id, pr.number, pr.head_sha, r.full_name from pull_request pr join repo r on r.id = pr.repo_id
                        where pr.repo_id = :repoId and pr.state = 'OPEN' and not pr.is_draft order by pr.id""")
                .param("repoId", repoId)
                .query((rs, n) -> new OpenPr(rs.getLong(1), rs.getInt(2), rs.getString(3), rs.getString(4)))
                .list();
    }

    /** Open findings of the given severities on one PR, counted per reviewer, limited to the given reviewers. */
    public Map<String, Long> openFindings(long prId, Collection<String> reviewers, Collection<String> severities) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (reviewers.isEmpty() || severities.isEmpty()) {
            return out;
        }
        jdbc.sql("""
                        select reviewer_id, count(*) from finding
                        where pr_id = :prId and outcome = 'OPEN' and reviewer_id in (:reviewers) and severity in (:severities)
                        group by reviewer_id order by reviewer_id""")
                .param("prId", prId)
                .param("reviewers", List.copyOf(reviewers))
                .param("severities", List.copyOf(severities))
                .query(rs -> {
                    out.put(rs.getString(1), rs.getLong(2));
                });
        return out;
    }

    public Optional<Stored> current(String gateId, long prId) {
        return jdbc.sql("select * from gate_decision where gate_id = :g and pr_id = :p")
                .param("g", gateId).param("p", prId)
                .query((rs, n) -> row(rs)).optional();
    }

    public List<Stored> forPr(long prId) {
        return jdbc.sql("select * from gate_decision where pr_id = :p order by gate_id")
                .param("p", prId).query((rs, n) -> row(rs)).list();
    }

    public void save(String gateId, long prId, String headSha, String state, String description, boolean published, String error) {
        jdbc.sql("""
                        insert into gate_decision (gate_id, pr_id, head_sha, state, description, decided_at, published, error)
                        values (:g, :p, :sha, :state, :desc, now(), :pub, :err)
                        on conflict (gate_id, pr_id) do update set head_sha = excluded.head_sha, state = excluded.state,
                            description = excluded.description, decided_at = excluded.decided_at,
                            published = excluded.published, error = excluded.error""")
                .param("g", gateId).param("p", prId).param("sha", headSha).param("state", state)
                .param("desc", description).param("pub", published).param("err", error)
                .update();
    }

    private static Stored row(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp t = rs.getTimestamp("decided_at");
        return new Stored(rs.getString("gate_id"), rs.getLong("pr_id"), rs.getString("head_sha"), rs.getString("state"),
                rs.getString("description"), t == null ? null : t.toInstant(), rs.getBoolean("published"), rs.getString("error"));
    }
}
