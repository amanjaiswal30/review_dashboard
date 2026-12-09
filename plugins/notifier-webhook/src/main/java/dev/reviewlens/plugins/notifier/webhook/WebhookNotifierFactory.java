package dev.reviewlens.plugins.notifier.webhook;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.port.Notifier;
import dev.reviewlens.core.port.PluginFactory;

import java.net.URI;

/**
 * {@code type: slack-webhook | teams-webhook | webhook}
 *
 * <pre>
 * - id: team-slack
 *   type: slack-webhook
 *   url: "${SLACK_WEBHOOK_URL}"
 * </pre>
 */
public class WebhookNotifierFactory implements PluginFactory<Notifier> {

    private final String type;
    private final WebhookNotifier.Format format;

    protected WebhookNotifierFactory(String type, WebhookNotifier.Format format) {
        this.type = type;
        this.format = format;
    }

    public WebhookNotifierFactory() {
        this("webhook", WebhookNotifier.Format.GENERIC);
    }

    @Override
    public String type() {
        return type;
    }

    @Override
    public Class<Notifier> port() {
        return Notifier.class;
    }

    @Override
    public Notifier create(PluginConfig config) {
        String url = config.string("url", "");
        if (url.isBlank() || url.startsWith("${")) {
            throw config.error("'url' is empty: set the webhook URL (usually via an environment variable)");
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw config.error("'url' is not a valid URL");
        }
        if (uri.getScheme() == null || !uri.getScheme().startsWith("http")) {
            throw config.error("'url' must start with https://");
        }
        return new WebhookNotifier(config.id(), uri, format);
    }

    public static final class Slack extends WebhookNotifierFactory {
        public Slack() {
            super("slack-webhook", WebhookNotifier.Format.SLACK);
        }
    }

    public static final class Teams extends WebhookNotifierFactory {
        public Teams() {
            super("teams-webhook", WebhookNotifier.Format.TEAMS);
        }
    }
}
