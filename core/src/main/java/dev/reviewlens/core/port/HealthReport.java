package dev.reviewlens.core.port;

import java.util.Map;

/** Result of a plugin self-check, shown in the readiness report and at /api/plugins. */
public record HealthReport(Status status, String summary, Map<String, Object> details) {

    public enum Status { OK, WARN, FAIL }

    public HealthReport {
        details = details == null ? Map.of() : Map.copyOf(details);
    }

    public static HealthReport ok(String summary) {
        return new HealthReport(Status.OK, summary, Map.of());
    }

    public static HealthReport ok(String summary, Map<String, Object> details) {
        return new HealthReport(Status.OK, summary, details);
    }

    public static HealthReport warn(String summary) {
        return new HealthReport(Status.WARN, summary, Map.of());
    }

    public static HealthReport fail(String summary) {
        return new HealthReport(Status.FAIL, summary, Map.of());
    }
}
