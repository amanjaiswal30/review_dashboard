package dev.reviewlens.core.port;

/** A message for people: a nudge, a digest, an alert. {@code link} may be null. */
public record Notification(String subject, String text, String link) {}
