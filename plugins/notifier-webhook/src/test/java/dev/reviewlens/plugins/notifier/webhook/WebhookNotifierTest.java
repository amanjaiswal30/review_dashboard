package dev.reviewlens.plugins.notifier.webhook;

import com.sun.net.httpserver.HttpServer;
import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.port.Notification;
import dev.reviewlens.core.port.Notifier;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookNotifierTest {

    private final Notification n = new Notification("Daily review digest", "3 PRs \"waiting\"\nline two", "https://dash/x");

    @Test
    void payloadsAreValidJsonInEachFormat() {
        URI u = URI.create("https://hooks.example/x");
        assertThat(new WebhookNotifier("s", u, WebhookNotifier.Format.SLACK).payload(n))
                .isEqualTo("{\"text\":\"*Daily review digest*\\n3 PRs \\\"waiting\\\"\\nline two\\n<https://dash/x|Open dashboard>\"}");
        assertThat(new WebhookNotifier("t", u, WebhookNotifier.Format.TEAMS).payload(n))
                .startsWith("{\"text\":\"**Daily review digest**\\n\\n3 PRs");
        assertThat(new WebhookNotifier("g", u, WebhookNotifier.Format.GENERIC).payload(new Notification("s", "t", null)))
                .isEqualTo("{\"subject\":\"s\",\"text\":\"t\",\"link\":null}");
    }

    @Test
    void postsToTheWebhook() throws Exception {
        List<String> bodies = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hook", ex -> {
            bodies.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        server.start();
        try {
            Notifier slack = new WebhookNotifierFactory.Slack().create(new PluginConfig(Map.of("id", "s", "type", "slack-webhook",
                    "url", "http://127.0.0.1:" + server.getAddress().getPort() + "/hook")));
            slack.send(n);
            assertThat(bodies).singleElement().asString().startsWith("{\"text\":\"*Daily review digest*");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsMissingUrl() {
        assertThatThrownBy(() -> new WebhookNotifierFactory.Teams().create(new PluginConfig(Map.of("id", "t", "type", "teams-webhook",
                "url", "${TEAMS_URL}")))).hasMessageContaining("'url' is empty");
    }
}
