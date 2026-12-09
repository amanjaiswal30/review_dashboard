package dev.reviewlens.plugins.source.github;

/** A failed call to the GitHub API. {@code transientError} means retrying later may succeed. */
public class GithubApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final boolean transientError;

    public GithubApiException(String message, boolean transientError) {
        super(message);
        this.transientError = transientError;
    }

    public GithubApiException(String message, boolean transientError, Throwable cause) {
        super(message, cause);
        this.transientError = transientError;
    }

    public boolean isTransient() {
        return transientError;
    }
}
