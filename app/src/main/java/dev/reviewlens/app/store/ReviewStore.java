package dev.reviewlens.app.store;

import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.PullRequestSnapshot;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.model.ReviewerStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** Writes normalised data. Every write is an upsert, so re-syncing the same PR is always safe. */
@Repository
public class ReviewStore {

    private final JdbcClient jdbc;

    public ReviewStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long repoId(RepoRef repo) {
        return jdbc.sql("""
                        insert into repo (source_id, full_name) values (:source, :name)
                        on conflict (source_id, full_name) do update set full_name = excluded.full_name
                        returning id""")
                .param("source", repo.sourceId())
                .param("name", repo.fullName())
                .query(Long.class).single();
    }

    public Instant cursor(long repoId) {
        OffsetDateTime t = jdbc.sql("select sync_cursor from repo where id = :id")
                .param("id", repoId)
                .query(OffsetDateTime.class).optional().orElse(null);
        return t == null ? null : t.toInstant();
    }

    public void saveCursor(long repoId, Instant cursor) {
        if (cursor == null) {
            return;
        }
        jdbc.sql("update repo set sync_cursor = greatest(coalesce(sync_cursor, :c), :c) where id = :id")
                .param("c", ts(cursor))
                .param("id", repoId)
                .update();
    }

    /** Upserts the PR and replaces its reviewer list. Returns the PR's row id. */
    public long upsertPullRequest(long repoId, PullRequestSnapshot pr) {
        long prId = jdbc.sql("""
                        insert into pull_request (repo_id, external_id, number, title, author, url, state, is_draft,
                            additions, deletions, changed_files, ci_state, created_at, ready_at, first_review_at,
                            merged_at, closed_at, updated_at, synced_at)
                        values (:repoId, :externalId, :number, :title, :author, :url, :state, :draft,
                            :additions, :deletions, :changedFiles, :ci, :createdAt, :readyAt, :firstReviewAt,
                            :mergedAt, :closedAt, :updatedAt, now())
                        on conflict (repo_id, external_id) do update set
                            number = excluded.number, title = excluded.title, author = excluded.author,
                            url = excluded.url, state = excluded.state, is_draft = excluded.is_draft,
                            additions = excluded.additions, deletions = excluded.deletions,
                            changed_files = excluded.changed_files, ci_state = excluded.ci_state,
                            ready_at = excluded.ready_at, first_review_at = excluded.first_review_at,
                            merged_at = excluded.merged_at, closed_at = excluded.closed_at,
                            updated_at = excluded.updated_at, synced_at = now()
                        returning id""")
                .param("repoId", repoId)
                .param("externalId", pr.externalId())
                .param("number", pr.number())
                .param("title", pr.title())
                .param("author", pr.author())
                .param("url", pr.url())
                .param("state", pr.state().name())
                .param("draft", pr.draft())
                .param("additions", pr.additions())
                .param("deletions", pr.deletions())
                .param("changedFiles", pr.changedFiles())
                .param("ci", pr.ci().name())
                .param("createdAt", ts(pr.createdAt() != null ? pr.createdAt() : Instant.now()))
                .param("readyAt", ts(pr.readyAt()))
                .param("firstReviewAt", ts(pr.firstReviewAt()))
                .param("mergedAt", ts(pr.mergedAt()))
                .param("closedAt", ts(pr.closedAt()))
                .param("updatedAt", ts(pr.updatedAt() != null ? pr.updatedAt() : Instant.now()))
                .query(Long.class).single();

        jdbc.sql("delete from pr_reviewer where pr_id = :id").param("id", prId).update();
        for (ReviewerStatus r : pr.reviewers()) {
            jdbc.sql("""
                            insert into pr_reviewer (pr_id, login, requested, state, responded_at)
                            values (:id, :login, :requested, :state, :respondedAt)
                            on conflict (pr_id, login) do nothing""")
                    .param("id", prId)
                    .param("login", r.login())
                    .param("requested", r.requested())
                    .param("state", r.state())
                    .param("respondedAt", ts(r.respondedAt()))
                    .update();
        }
        return prId;
    }

    /**
     * Upserts one reviewer's findings for a PR. Findings of that reviewer that are no longer
     * reported (e.g. an annotation gone on a new commit, or a regex change) are marked resolved.
     */
    public void replaceFindings(long prId, String reviewerId, List<Finding> findings) {
        for (Finding f : findings) {
            jdbc.sql("""
                            insert into finding (pr_id, reviewer_id, external_id, thread_id, path, line, severity,
                                category, summary, url, is_resolved, created_at)
                            values (:prId, :reviewer, :externalId, :threadId, :path, :line, :severity,
                                :category, :summary, :url, :resolved, :createdAt)
                            on conflict (pr_id, reviewer_id, external_id) do update set
                                thread_id = excluded.thread_id, path = excluded.path, line = excluded.line,
                                severity = excluded.severity, category = excluded.category,
                                summary = excluded.summary, url = excluded.url,
                                is_resolved = excluded.is_resolved""")
                    .param("prId", prId)
                    .param("reviewer", reviewerId)
                    .param("externalId", f.externalId())
                    .param("threadId", f.threadId())
                    .param("path", f.path())
                    .param("line", f.line())
                    .param("severity", f.severity().name())
                    .param("category", f.category())
                    .param("summary", f.summary())
                    .param("url", f.url())
                    .param("resolved", f.resolved())
                    .param("createdAt", ts(f.createdAt()))
                    .update();
        }
        List<String> current = findings.stream().map(Finding::externalId).toList();
        if (current.isEmpty()) {
            jdbc.sql("update finding set is_resolved = true where pr_id = :prId and reviewer_id = :reviewer and not is_resolved")
                    .param("prId", prId).param("reviewer", reviewerId).update();
        } else {
            jdbc.sql("""
                            update finding set is_resolved = true
                            where pr_id = :prId and reviewer_id = :reviewer and not is_resolved
                              and external_id not in (:current)""")
                    .param("prId", prId).param("reviewer", reviewerId).param("current", current).update();
        }
    }

    static OffsetDateTime ts(Instant i) {
        return i == null ? null : OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
    }
}
