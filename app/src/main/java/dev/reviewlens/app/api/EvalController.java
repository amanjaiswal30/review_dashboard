package dev.reviewlens.app.api;

import dev.reviewlens.app.eval.EvalService;
import dev.reviewlens.app.eval.EvalStore;
import dev.reviewlens.app.plugin.PluginRegistry;
import dev.reviewlens.core.port.ReplayableReviewer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class EvalController {

    private final EvalService eval;
    private final EvalStore store;
    private final PluginRegistry registry;

    public EvalController(EvalService eval, EvalStore store, PluginRegistry registry) {
        this.eval = eval;
        this.store = store;
        this.registry = registry;
    }

    /** Replayers available, live reviewers' recorded scores, and recent runs, for the Replay page. */
    @GetMapping("/api/eval")
    public Map<String, Object> overview() {
        return Map.of(
                "replayers", registry.replayers().stream().map(ReplayableReviewer::id).toList(),
                "caseCount", eval.cases(EvalService.MAX_PRS_LIMIT).size(),
                "recorded", store.recorded(),
                "runs", store.runs(50));
    }

    @GetMapping("/api/eval/cases")
    public List<EvalStore.EvalCase> cases(@RequestParam(value = "limit", defaultValue = "50") int limit) {
        return eval.cases(limit);
    }

    @PostMapping("/api/eval/runs")
    public Map<String, Object> start(@RequestParam("reviewer") String reviewer,
                                     @RequestParam(value = "maxPrs", defaultValue = "25") int maxPrs) {
        return Map.of("runId", eval.start(reviewer, maxPrs));
    }

    @GetMapping("/api/eval/runs/{id}")
    public Map<String, Object> run(@PathVariable("id") long id) {
        return Map.of("score", store.run(id), "results", store.results(id));
    }
}
