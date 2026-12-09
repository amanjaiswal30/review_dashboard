package dev.reviewlens.app.api;

import dev.reviewlens.app.plugin.PluginRegistry;
import dev.reviewlens.app.plugin.ReadinessService;
import dev.reviewlens.app.queue.QueueRepository;
import dev.reviewlens.app.queue.QueueView;
import dev.reviewlens.app.sync.SyncEngine;
import dev.reviewlens.core.port.Notifier;
import dev.reviewlens.core.port.ReviewerAdapter;
import dev.reviewlens.core.port.SourceConnector;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/api")
public class ApiController {

    private final QueueRepository queue;
    private final ReadinessService readiness;
    private final PluginRegistry registry;
    private final SyncEngine sync;

    public ApiController(QueueRepository queue, ReadinessService readiness, PluginRegistry registry, SyncEngine sync) {
        this.queue = queue;
        this.readiness = readiness;
        this.registry = registry;
        this.sync = sync;
    }

    /** Ranked open PRs. All filters optional; {@code reviewer} = a requested human reviewer's login. */
    @GetMapping("/queue")
    public List<QueueView.QueueItem> queue(@RequestParam(required = false) String source,
                                           @RequestParam(required = false) String repo,
                                           @RequestParam(required = false) String author,
                                           @RequestParam(required = false) String reviewer) {
        return queue.queue(new QueueRepository.Filters(source, repo, author, reviewer));
    }

    @GetMapping("/prs/{id}")
    public QueueView.PrDetail pr(@PathVariable long id) {
        return queue.pr(id).orElseThrow(() -> new NoSuchElementException("pull request " + id + " not found"));
    }

    @GetMapping("/summary")
    public QueueView.Summary summary() {
        return queue.summary();
    }

    /** What is plugged in, which plugin types are available, and each plugin's last self-check. */
    @GetMapping("/plugins")
    public Map<String, Object> plugins() {
        return Map.of(
                "configured", readiness.current(),
                "availableTypes", Map.of(
                        "sources", registry.availableTypes(SourceConnector.class),
                        "reviewers", registry.availableTypes(ReviewerAdapter.class),
                        "notifiers", registry.availableTypes(Notifier.class),
                        "gates", registry.availableTypes(dev.reviewlens.core.port.Gate.class),
                        "replayers", registry.availableTypes(dev.reviewlens.core.port.ReplayableReviewer.class)));
    }

    /** Re-runs every plugin self-check now. */
    @PostMapping("/plugins/check")
    public List<ReadinessService.CheckResult> recheck() {
        return readiness.checkAll();
    }

    @GetMapping("/sync/status")
    public List<SyncEngine.SourceStatus> syncStatus() {
        return sync.status();
    }

    /** Triggers a sync cycle in the background. */
    @PostMapping("/sync")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, String> syncNow() {
        Thread t = new Thread(sync::runAll, "manual-sync");
        t.setDaemon(true);
        t.start();
        return Map.of("status", "started");
    }
}
