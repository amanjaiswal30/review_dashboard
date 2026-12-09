package dev.reviewlens.plugins.notifier.log;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.port.Gate;
import dev.reviewlens.core.port.GateDecision;
import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.PluginFactory;

/** {@code type: log} gate: writes each decision to the application log instead of a code host. For demos and trials. */
public final class LogGateFactory implements PluginFactory<Gate> {

    private static final System.Logger LOG = System.getLogger("review-gate");

    @Override
    public String type() {
        return "log";
    }

    @Override
    public Class<Gate> port() {
        return Gate.class;
    }

    @Override
    public Gate create(PluginConfig config) {
        String id = config.id();
        return new Gate() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public void publish(GateDecision d) {
                LOG.log(System.Logger.Level.INFO, "[{0}] {1}#{2} {3}: {4}", id, d.repo().fullName(), d.prNumber(), d.state(), d.description());
            }

            @Override
            public HealthReport check() {
                return HealthReport.ok("logs gate decisions");
            }
        };
    }
}
