package dev.reviewlens.plugins.source.github;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.port.PluginFactory;
import dev.reviewlens.core.port.SourceConnector;

import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;

/**
 * {@code type: github} — github.com, GitHub Enterprise Cloud (incl. GHE.com) and Enterprise Server.
 *
 * <pre>
 * - id: my-github
 *   type: github
 *   graphqlUrl: https://api.github.com/graphql      # GHES: https://HOST/api/graphql
 *   auth: { type: token, token: "${SOURCE_TOKEN}" }   # quotes needed inside { }
 *   repos: [owner/repo-a, owner/repo-b]
 *   botLogins: [some-service-user]                  # optional: users to treat as bots
 *   restUrl: https://HOST/api/v3                    # optional; derived from graphqlUrl
 *   timeout: 30s                                    # optional
 *   maxRateLimitWait: 5m                            # optional
 * </pre>
 */
public final class GithubSourceFactory implements PluginFactory<SourceConnector> {

    static final String DEFAULT_GRAPHQL_URL = "https://api.github.com/graphql";

    /**
     * REST base from the GraphQL URL: https://api.github.com/graphql → https://api.github.com,
     * https://HOST/api/graphql → https://HOST/api/v3, https://api.SUB.ghe.com/graphql → https://api.SUB.ghe.com.
     */
    static String deriveRestBase(String graphqlUrl) {
        String base = graphqlUrl.replaceAll("/+$", "");
        if (base.endsWith("/graphql")) {
            base = base.substring(0, base.length() - "/graphql".length());
        }
        return base.endsWith("/api") ? base + "/v3" : base;
    }

    @Override
    public String type() {
        return "github";
    }

    @Override
    public Class<SourceConnector> port() {
        return SourceConnector.class;
    }

    @Override
    public SourceConnector create(PluginConfig config) {
        URI endpoint;
        try {
            endpoint = URI.create(config.string("graphqlUrl", DEFAULT_GRAPHQL_URL));
        } catch (IllegalArgumentException e) {
            throw config.error("'graphqlUrl' is not a valid URL");
        }
        if (endpoint.getScheme() == null || !endpoint.getScheme().startsWith("http")) {
            throw config.error("'graphqlUrl' must start with https://");
        }

        PluginConfig auth = config.section("auth");
        String authType = auth.string("type", "token");
        if (!"token".equals(authType)) {
            throw config.error("auth.type '" + authType + "' is not supported yet; use 'token'");
        }
        String token = auth.string("token", "");
        if (token.isBlank() || token.startsWith("${")) {
            throw config.error("auth.token is empty: set the environment variable it refers to (e.g. SOURCE_TOKEN)");
        }

        List<String> repos = config.requiredStringList("repos");
        for (String repo : repos) {
            if (!repo.matches("[^/\\s]+/[^/\\s]+")) {
                throw config.error("repo '" + repo + "' must look like owner/name");
            }
        }

        String restBase = config.string("restUrl", deriveRestBase(endpoint.toString()));
        GithubClient client = new GithubClient(endpoint, restBase, token,
                config.duration("timeout", Duration.ofSeconds(30)),
                config.duration("maxRateLimitWait", Duration.ofMinutes(5)));
        GithubMapper mapper = new GithubMapper(new HashSet<>(config.stringList("botLogins")));
        return new GithubSource(config.id(), client, mapper, repos);
    }
}
