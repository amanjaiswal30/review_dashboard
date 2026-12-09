package dev.reviewlens.app.config;

import dev.reviewlens.core.escape.FixRules;

import java.time.Duration;

/** {@code escapes:} section of the config file. */
public record EscapeSettings(boolean enabled, Duration interval, FixRules rules) {

    public static EscapeSettings defaults() {
        return new EscapeSettings(true, Duration.ofHours(6), FixRules.defaults());
    }
}
