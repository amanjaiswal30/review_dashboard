package dev.reviewlens.app.config;

import java.util.List;

/**
 * {@code digest:} section. {@code cron} uses Spring's 6-field format (second minute hour day month weekday)
 * in the server's time zone. {@code notifiers} empty = send to every configured notifier.
 */
public record DigestSettings(boolean enabled, String cron, int slaHours, List<String> notifiers, String dashboardUrl) {

    public static DigestSettings defaults() {
        return new DigestSettings(false, "0 30 9 * * MON-FRI", 24, List.of(), null);
    }
}
