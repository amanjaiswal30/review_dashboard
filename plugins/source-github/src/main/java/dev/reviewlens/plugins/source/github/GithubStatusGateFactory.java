package dev.reviewlens.plugins.source.github;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.port.Gate;
import dev.reviewlens.core.port.PluginFactory;

import java.net.URI;
import java.time.Duration;

/**
 * {@code type: github-status}
 *
 * <pre>
 * - id: review-gate
 *   type: github-status
 *   graphqlUrl: https://api.github.com/graphql     # used to derive the REST URL; or set restUrl
 *   auth: { type: token, token: "${GATE_TOKEN}" }  # needs Commit statuses: write
 *   context: review-dashboard/ai-findings
 *   # policy keys read by the app: repos, severities, minFixRate, dryRun, dashboardUrl
 * </pre>
 */
public final class GithubStatusGateFactory implements PluginFactory<Gate> {

    @Override
    public String type() {
        return "github-status";
    }

    @Override
    public Class<Gate> port() {
        return Gate.class;
    }

    @Override
    public Gate create(PluginConfig config) {
        String graphql = config.string("graphqlUrl", GithubSourceFactory.DEFAULT_GRAPHQL_URL);
        String rest = config.string("restUrl", GithubSourceFactory.deriveRestBase(graphql));
        String token = config.section("auth").string("token", "");
        if (token.isBlank() || token.startsWith("${")) {
            throw config.error("auth.token is empty: set the environment variable it refers to");
        }
        GithubClient client = new GithubClient(URI.create(graphql), rest, token, Duration.ofSeconds(20), Duration.ofMinutes(1));
        return new GithubStatusGate(config.id(), client, config.string("context", "review-dashboard/ai-findings"));
    }
}
