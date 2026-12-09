package dev.reviewlens.plugins.notifier.log;

import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.Notification;
import dev.reviewlens.core.port.Notifier;

/** Writes notifications to the application log. Useful for local runs and as a template. */
public final class LogNotifier implements Notifier {

    private static final System.Logger LOG = System.getLogger(LogNotifier.class.getName());

    private final String id;

    public LogNotifier(String id) {
        this.id = id;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public void send(Notification n) {
        LOG.log(System.Logger.Level.INFO, "[{0}] {1}: {2}{3}", id, n.subject(), n.text(),
                n.link() == null ? "" : " (" + n.link() + ")");
    }

    @Override
    public HealthReport check() {
        return HealthReport.ok("logging notifications");
    }
}
