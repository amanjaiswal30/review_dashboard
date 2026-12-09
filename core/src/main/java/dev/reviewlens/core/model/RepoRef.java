package dev.reviewlens.core.model;

import java.util.Objects;

/** A repository on a configured source, e.g. ("my-github", "owner/repo"). */
public record RepoRef(String sourceId, String fullName) {
    public RepoRef {
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(fullName, "fullName");
        if (!fullName.contains("/")) {
            throw new IllegalArgumentException("repository must be 'owner/name': " + fullName);
        }
    }

    public String owner() {
        return fullName.substring(0, fullName.indexOf('/'));
    }

    public String name() {
        return fullName.substring(fullName.indexOf('/') + 1);
    }
}
