package dev.reviewlens.app.gate;

import dev.reviewlens.app.config.ReviewLensConfig;
import dev.reviewlens.app.plugin.PluginRegistry;
import dev.reviewlens.app.scorecard.ScorecardRepository;
import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.model.RepoRef;
import dev.reviewlens.core.port.Gate;
import dev.reviewlens.core.port.GateDecision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Turns findings into a merge-gate decision per open PR, and publishes it through each configured {@link Gate}.
 * A decision is only re-published when it changes (state, description or head commit), so a sync every few
 * minutes doesn't spam the code host. In dry-run mode decisions are stored and shown in the UI only.
 */
@Service
public class GateService {

    private static final Logger log = LoggerFactory.getLogger(GateService.class);

    private final PluginRegistry registry;
    private final GateStore store;
    private final ScorecardRepository scorecards;
    private final Map<String, GatePolicy> policies = new LinkedHashMap<>();

    public GateService(PluginRegistry registry, GateStore store, ScorecardRepository scorecards, ReviewLensConfig config) {
        this.registry = registry;
        this.store = store;
        this.scorecards = scorecards;
        for (PluginConfig c : config.gates()) {
            policies.put(c.id(), GatePolicy.from(c));
        }
    }

    public Map<String, GatePolicy> policies() {
        return policies;
    }

    /** Evaluate every open PR of one repository. Called after each sync of that repository. */
    public int evaluate(RepoRef repo, long repoId) {
        if (registry.gates().isEmpty()) {
            return 0;
        }
        List<dev.reviewlens.app.scorecard.ReviewerScore> scores = null;
        int published = 0;
        for (Gate gate : registry.gates()) {
            GatePolicy policy = policies.get(gate.id());
            if (policy == null || !policy.appliesTo(repo.fullName())) {
                continue;
            }
            if (scores == null) {
                scores = scorecards.scorecard(GatePolicy.TRUST_WINDOW_DAYS);
            }
            Set<String> gateTrusted = policy.trusted(scores);
            List<String> severities = policy.severities().stream().map(Enum::name).toList();
            for (GateStore.OpenPr pr : store.openPrs(repoId)) {
                Map<String, Long> open = store.openFindings(pr.id(), gateTrusted, severities);
                GateDecision.State state = policy.state(open);
                String desc = policy.describe(open, gateTrusted);
                Optional<GateStore.Stored> prev = store.current(gate.id(), pr.id());
                boolean unchanged = prev.isPresent() && prev.get().state().equals(state.name())
                        && prev.get().description().equals(desc) && Objects.equals(prev.get().headSha(), pr.headSha());
                if (unchanged && (policy.dryRun() || prev.get().published())) {
                    continue;
                }
                boolean pub = false;
                String error = null;
                if (!policy.dryRun() && pr.headSha() != null) {
                    try {
                        gate.publish(new GateDecision(repo, pr.number(), pr.headSha(), state, desc,
                                policy.dashboardUrl() == null ? null : policy.dashboardUrl() + "/prs/" + pr.id()));
                        pub = true;
                        published++;
                    } catch (RuntimeException e) {
                        error = e.getMessage();
                        log.warn("gate {} could not publish for {}#{}: {}", gate.id(), repo.fullName(), pr.number(), error);
                    }
                }
                store.save(gate.id(), pr.id(), pr.headSha(), state.name(), desc, pub, error);
            }
        }
        return published;
    }

    public List<GateStore.Stored> decisions(long prId) {
        return store.forPr(prId);
    }
}
