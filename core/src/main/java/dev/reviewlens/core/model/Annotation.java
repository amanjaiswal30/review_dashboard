package dev.reviewlens.core.model;

/**
 * A check-run (or equivalent) annotation on the PR's latest commit.
 * {@code level} is the host's raw level string, e.g. FAILURE / WARNING / NOTICE on GitHub.
 */
public record Annotation(String checkName, String path, Integer line,
                         String level, String title, String message) {}
