package dev.reviewlens.core.model;

import java.util.Locale;

public enum Severity {
    CRITICAL, HIGH, MEDIUM, LOW, UNKNOWN;

    /** Lenient parse used by config: "high", "HIGH", " High " all work. */
    public static Severity parse(String value) {
        if (value == null) {
            throw new IllegalArgumentException("severity is null");
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown severity '" + value + "'; use CRITICAL, HIGH, MEDIUM, LOW or UNKNOWN", e);
        }
    }
}
