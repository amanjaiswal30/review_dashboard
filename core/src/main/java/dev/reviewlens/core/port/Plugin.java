package dev.reviewlens.core.port;

/** Common shape of every plugin: a configured id and a self-check for the readiness report. */
public interface Plugin {

    /** The {@code id} from the config file, unique per port. */
    String id();

    /**
     * Cheap self-check run at start-up and on demand: token valid, endpoint reachable, etc.
     * Must not throw; report problems in the returned {@link HealthReport}.
     */
    default HealthReport check() {
        return HealthReport.ok("no self-check implemented");
    }
}
