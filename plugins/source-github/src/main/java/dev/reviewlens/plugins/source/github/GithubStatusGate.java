package dev.reviewlens.plugins.source.github;

import dev.reviewlens.core.port.Gate;
import dev.reviewlens.core.port.GateDecision;
import dev.reviewlens.core.port.HealthReport;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Publishes a commit status (the check mark/cross on a PR) through the REST API. Works with a personal
 * access token that has "Commit statuses: write"; branch protection can then require the context.
 */
public final class GithubStatusGate implements Gate {

    private final String id;
    private final GithubClient client;
    private final String context;

    GithubStatusGate(String id, GithubClient client, String context) {
        this.id = id;
        this.client = client;
        this.context = context;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public void publish(GateDecision d) {
        if (d.headSha() == null) {
            return; // nothing to attach the status to
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("state", d.state().name().toLowerCase());
        body.put("context", context);
        String desc = d.description() == null ? "" : d.description();
        body.put("description", desc.length() <= 140 ? desc : desc.substring(0, 139) + "…");
        if (d.targetUrl() != null) {
            body.put("target_url", d.targetUrl());
        }
        client.restPost("/repos/" + d.repo().owner() + "/" + d.repo().name() + "/statuses/" + d.headSha(), body);
    }

    @Override
    public HealthReport check() {
        return HealthReport.ok("publishes commit status '" + context + "'");
    }
}
