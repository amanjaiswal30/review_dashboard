package dev.reviewlens.core.port;

/**
 * Plug point for reporting a pass/fail status back to the code host (GitHub commit status,
 * GitLab commit status, ...). The core decides; the gate only publishes.
 */
public interface Gate extends Plugin {

    void publish(GateDecision decision);
}
