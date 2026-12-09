package dev.reviewlens.app.plugin;

import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.Plugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Runs every plugin's self-check at start-up and on demand; feeds /api/plugins and the start-up log. */
@Service
public class ReadinessService {

    private static final Logger log = LoggerFactory.getLogger(ReadinessService.class);

    private final PluginRegistry registry;
    private final Map<String, CheckResult> results = new ConcurrentHashMap<>();

    public record CheckResult(String port, String id, String type, HealthReport report, Instant checkedAt) {}

    public ReadinessService(PluginRegistry registry) {
        this.registry = registry;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        Thread t = new Thread(this::checkAll, "readiness");
        t.setDaemon(true);
        t.start();
    }

    public List<CheckResult> checkAll() {
        Map<String, Plugin> all = new java.util.HashMap<>();
        registry.sources().forEach(p -> all.put("SourceConnector:" + p.id(), p));
        registry.reviewers().forEach(p -> all.put("ReviewerAdapter:" + p.id(), p));
        registry.notifiers().forEach(p -> all.put("Notifier:" + p.id(), p));
        registry.gates().forEach(p -> all.put("Gate:" + p.id(), p));
        registry.replayers().forEach(p -> all.put("ReplayableReviewer:" + p.id(), p));
        StringBuilder report = new StringBuilder("Readiness report:");
        for (PluginRegistry.PluginInfo info : registry.configured()) {
            Plugin plugin = all.get(info.port() + ":" + info.id());
            HealthReport r;
            try {
                r = plugin.check();
            } catch (RuntimeException e) {
                r = HealthReport.fail("self-check threw " + e);
            }
            results.put(info.port() + ":" + info.id(), new CheckResult(info.port(), info.id(), info.type(), r, Instant.now()));
            report.append("\n  ").append(r.status()).append("  ").append(info.port()).append(' ')
                    .append(info.id()).append(" (").append(info.type()).append("): ").append(r.summary());
        }
        log.info(report.toString());
        return current();
    }

    public List<CheckResult> current() {
        return registry.configured().stream()
                .map(i -> results.getOrDefault(i.port() + ":" + i.id(),
                        new CheckResult(i.port(), i.id(), i.type(), HealthReport.warn("not checked yet"), null)))
                .toList();
    }
}
