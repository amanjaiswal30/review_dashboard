package dev.reviewlens.plugins.source.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * Minimal GitHub GraphQL client: auth, retries on transient errors, and rate-limit pacing.
 * Works against any GitHub flavour; only the endpoint URL differs.
 */
class GithubClient {

    private static final System.Logger LOG = System.getLogger(GithubClient.class.getName());
    private static final int MAX_ATTEMPTS = 3;

    private final URI endpoint;
    private final String token;
    private final HttpClient http;
    private final ObjectMapper json;
    private final Clock clock;
    private final Duration maxRateLimitWait;
    private final Sleeper sleeper;

    private volatile RateLimit lastRateLimit;

    interface Sleeper {
        void sleep(Duration d) throws InterruptedException;
    }

    record RateLimit(int limit, int remaining, Instant resetAt) {}

    GithubClient(URI endpoint, String token, Duration timeout, Duration maxRateLimitWait) {
        this(endpoint, token, HttpClient.newBuilder().connectTimeout(timeout).build(),
                new ObjectMapper(), Clock.systemUTC(), maxRateLimitWait, d -> Thread.sleep(d.toMillis()));
    }

    GithubClient(URI endpoint, String token, HttpClient http, ObjectMapper json, Clock clock,
                 Duration maxRateLimitWait, Sleeper sleeper) {
        this.endpoint = endpoint;
        this.token = token;
        this.http = http;
        this.json = json;
        this.clock = clock;
        this.maxRateLimitWait = maxRateLimitWait;
        this.sleeper = sleeper;
    }

    Optional<RateLimit> lastRateLimit() {
        return Optional.ofNullable(lastRateLimit);
    }

    /** Runs a GraphQL document and returns its {@code data} node. Throws on HTTP or GraphQL errors. */
    JsonNode query(String document, Map<String, ?> variables) {
        paceForRateLimit();
        ObjectNode body = json.createObjectNode();
        body.put("query", document);
        body.set("variables", json.valueToTree(variables == null ? Map.of() : variables));

        GithubApiException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder(endpoint)
                        .timeout(Duration.ofSeconds(60))
                        .header("Authorization", "bearer " + token)
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json")
                        .header("User-Agent", "review-dashboard")
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                        .build();
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();

                if (status == 401) {
                    throw new GithubApiException("401 Unauthorized from " + endpoint + ": check the token", false);
                }
                if (status == 403 || status == 429) {
                    Duration wait = retryAfter(response).orElse(Duration.ofSeconds(60));
                    last = new GithubApiException(status + " from " + endpoint + " (rate limited or forbidden)", true);
                    if (attempt < MAX_ATTEMPTS && wait.compareTo(maxRateLimitWait) <= 0) {
                        LOG.log(System.Logger.Level.WARNING, "GitHub returned {0}; waiting {1}s", status, wait.toSeconds());
                        sleeper.sleep(wait);
                        continue;
                    }
                    throw last;
                }
                if (status >= 500) {
                    last = new GithubApiException(status + " from " + endpoint, true);
                    sleeper.sleep(Duration.ofSeconds(2L * attempt));
                    continue;
                }
                if (status != 200) {
                    throw new GithubApiException("HTTP " + status + " from " + endpoint + ": " + abbreviate(response.body()), false);
                }

                JsonNode root = json.readTree(response.body());
                JsonNode errors = root.path("errors");
                if (errors.isArray() && !errors.isEmpty()) {
                    throw new GithubApiException("GraphQL error: " + abbreviate(errors.toString()), false);
                }
                JsonNode data = root.path("data");
                recordRateLimit(data.path("rateLimit"));
                return data;
            } catch (IOException e) {
                last = new GithubApiException("I/O error calling " + endpoint + ": " + e.getMessage(), true, e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new GithubApiException("interrupted", false, e);
            }
        }
        throw last;
    }

    private void paceForRateLimit() {
        RateLimit rl = lastRateLimit;
        if (rl == null || rl.limit() <= 0) {
            return;
        }
        int floor = Math.max(50, rl.limit() / 10);
        if (rl.remaining() > floor) {
            return;
        }
        Duration wait = Duration.between(clock.instant(), rl.resetAt());
        if (wait.isNegative() || wait.isZero()) {
            return;
        }
        if (wait.compareTo(maxRateLimitWait) > 0) {
            throw new GithubApiException("rate limit low (" + rl.remaining() + "/" + rl.limit()
                    + "); resets at " + rl.resetAt() + ", skipping this cycle", true);
        }
        LOG.log(System.Logger.Level.WARNING, "GitHub rate limit low ({0} left); waiting {1}s", rl.remaining(), wait.toSeconds());
        try {
            sleeper.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GithubApiException("interrupted", false, e);
        }
    }

    private void recordRateLimit(JsonNode node) {
        if (node.isMissingNode() || node.isNull()) {
            return;
        }
        Instant reset = node.hasNonNull("resetAt") ? Instant.parse(node.get("resetAt").asText()) : clock.instant();
        lastRateLimit = new RateLimit(node.path("limit").asInt(0), node.path("remaining").asInt(0), reset);
    }

    private Optional<Duration> retryAfter(HttpResponse<?> response) {
        Optional<String> retryAfter = response.headers().firstValue("Retry-After");
        if (retryAfter.isPresent()) {
            try {
                return Optional.of(Duration.ofSeconds(Long.parseLong(retryAfter.get().trim())));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        Optional<String> reset = response.headers().firstValue("X-RateLimit-Reset");
        if (reset.isPresent()) {
            try {
                Duration d = Duration.between(clock.instant(), Instant.ofEpochSecond(Long.parseLong(reset.get().trim())));
                return Optional.of(d.isNegative() ? Duration.ZERO : d);
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return Optional.empty();
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() <= 500 ? s : s.substring(0, 500) + "…";
    }
}
