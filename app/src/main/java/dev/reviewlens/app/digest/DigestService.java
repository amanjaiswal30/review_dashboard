package dev.reviewlens.app.digest;

import dev.reviewlens.app.config.DigestSettings;
import dev.reviewlens.app.config.ReviewLensConfig;
import dev.reviewlens.app.escape.EscapeStore;
import dev.reviewlens.app.plugin.PluginRegistry;
import dev.reviewlens.app.scorecard.ReviewerScore;
import dev.reviewlens.app.scorecard.ScorecardRepository;
import dev.reviewlens.core.port.Notification;
import dev.reviewlens.core.port.Notifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A short daily message: PRs waiting past the review SLA, PRs merged in the last day with unaddressed
 * high-severity AI findings, newly detected escapes, and one line per AI reviewer. Sent through notifiers.
 */
@Service
public class DigestService implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(DigestService.class);
    private static final int MAX_ITEMS = 10;

    private final JdbcClient jdbc;
    private final PluginRegistry registry;
    private final ScorecardRepository scorecards;
    private final EscapeStore escapes;
    private final DigestSettings settings;

    public DigestService(JdbcClient jdbc, PluginRegistry registry, ScorecardRepository scorecards, EscapeStore escapes,
                         ReviewLensConfig config) {
        this.jdbc = jdbc;
        this.registry = registry;
        this.scorecards = scorecards;
        this.escapes = escapes;
        this.settings = config.digest();
    }

    public DigestSettings settings() {
        return settings;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (settings.enabled()) {
            registrar.addCronTask(() -> {
                try {
                    send();
                } catch (RuntimeException e) {
                    log.warn("digest failed: {}", e.getMessage());
                }
            }, settings.cron());
        }
    }

    public Digest build() {
        List<Digest.Item> waiting = jdbc.sql("""
                        select r.full_name, pr.number, pr.title, pr.url,
                               floor(extract(epoch from now() - coalesce(pr.ready_at, pr.created_at)) / 3600)::int as hours
                        from pull_request pr join repo r on r.id = pr.repo_id
                        where pr.state = 'OPEN' and not pr.is_draft and pr.first_review_at is null
                          and coalesce(pr.ready_at, pr.created_at) < now() - make_interval(hours => :sla)
                        order by coalesce(pr.ready_at, pr.created_at) limit :lim""")
                .param("sla", settings.slaHours()).param("lim", MAX_ITEMS)
                .query((rs, n) -> new Digest.Item(rs.getString(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                        "waiting " + rs.getInt(5) + " hours for a first review"))
                .list();
        List<Digest.Item> merged = jdbc.sql("""
                        select r.full_name, pr.number, pr.title, pr.url, count(*) as n,
                               string_agg(distinct f.reviewer_id, ', ') as reviewers
                        from pull_request pr join repo r on r.id = pr.repo_id
                        join finding f on f.pr_id = pr.id
                        where pr.merged_at > now() - interval '1 day'
                          and f.severity in ('CRITICAL', 'HIGH') and f.outcome in ('OPEN', 'IGNORED')
                        group by r.full_name, pr.number, pr.title, pr.url, pr.merged_at
                        order by pr.merged_at desc limit :lim""")
                .param("lim", MAX_ITEMS)
                .query((rs, n) -> new Digest.Item(rs.getString(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getLong(5) + " serious AI comment(s) left unanswered (" + rs.getString(6) + ")"))
                .list();
        Map<String, Digest.Item> escaped = new LinkedHashMap<>();
        for (EscapeStore.EscapeRow e : escapes.escapes(1)) {
            escaped.merge(e.repo() + "#" + e.introducingNumber(), new Digest.Item(e.repo(), e.introducingNumber(), e.introducingTitle(), e.fixUrl(),
                    e.reviewerId() + " warned about it; bug fixed later in #" + e.fixNumber()), (a, b) -> a);
        }
        List<String> lines = new ArrayList<>();
        for (ReviewerScore s : scorecards.scorecard(30)) {
            var c = s.counts();
            lines.add(s.reviewerId() + ": " + c.total() + " comments, " + pct(c.fixRate()) + " acted on, "
                    + pct(c.noiseRate()) + " rejected, " + c.escaped() + " became bugs" + (c.lowSample() ? " (too early to judge)" : ""));
        }
        List<Digest.Item> esc = escaped.values().stream().limit(MAX_ITEMS).toList();
        String link = settings.dashboardUrl();
        String subject = "Daily review summary: " + waiting.size() + " PRs waiting, " + merged.size() + " risky merges, "
                + esc.size() + (esc.size() == 1 ? " warning that became a bug" : " warnings that became bugs");
        return new Digest(Instant.now(), settings.slaHours(), waiting, merged, esc, lines, subject,
                text(waiting, merged, esc, lines), link);
    }

    /** Sends to the configured notifiers (all of them when none are named). Skips when there's nothing to say. */
    public Map<String, String> send() {
        Digest d = build();
        Map<String, String> result = new LinkedHashMap<>();
        if (d.isEmpty()) {
            result.put("*", "skipped: nothing to report");
            return result;
        }
        Notification n = new Notification(d.subject(), d.text(), d.link());
        for (Notifier notifier : registry.notifiers()) {
            if (!settings.notifiers().isEmpty() && !settings.notifiers().contains(notifier.id())) {
                continue;
            }
            try {
                notifier.send(n);
                result.put(notifier.id(), "sent");
            } catch (RuntimeException e) {
                result.put(notifier.id(), "failed: " + e.getMessage());
                log.warn("digest via {} failed: {}", notifier.id(), e.getMessage());
            }
        }
        if (result.isEmpty()) {
            result.put("*", "no notifier configured");
        }
        return result;
    }

    static String text(List<Digest.Item> waiting, List<Digest.Item> merged, List<Digest.Item> escapes, List<String> scorecard) {
        StringBuilder b = new StringBuilder();
        section(b, "Waiting too long for a first review", waiting);
        section(b, "Merged in the last day with serious AI comments unanswered", merged);
        section(b, "AI warnings that became bugs (ignored, then fixed later)", escapes);
        if (!scorecard.isEmpty()) {
            b.append("AI bots, last 30 days:\n");
            scorecard.forEach(l -> b.append("• ").append(l).append('\n'));
        }
        return b.toString().strip();
    }

    private static void section(StringBuilder b, String title, List<Digest.Item> items) {
        if (items.isEmpty()) {
            return;
        }
        b.append(title).append(":\n");
        for (Digest.Item i : items) {
            b.append("• ").append(i.repo()).append('#').append(i.number()).append(' ').append(i.title())
                    .append(" — ").append(i.detail()).append('\n');
        }
        b.append('\n');
    }

    private static String pct(Double v) {
        return v == null ? "–" : v + "%";
    }
}
