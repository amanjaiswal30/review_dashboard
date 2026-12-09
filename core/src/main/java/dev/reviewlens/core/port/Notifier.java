package dev.reviewlens.core.port;

/** Plug point for sending notifications (log, Slack, Teams, email, ...). */
public interface Notifier extends Plugin {

    void send(Notification notification);
}
