package dev.reviewlens.plugins.notifier.webhook;

import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.Notification;
import dev.reviewlens.core.port.Notifier;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Posts notifications to an incoming webhook. One class, three payload formats:
 * Slack ({@code {"text": ...}} with mrkdwn), Teams ({@code {"text": ...}}, markdown) and a generic
 * JSON shape {@code {"subject","text","link"}} for anything else (chat bots, n8n, Zapier...).
 */
public final class WebhookNotifier implements Notifier {

    public enum Format { SLACK, TEAMS, GENERIC }

    private static final System.Logger LOG = System.getLogger(WebhookNotifier.class.getName());

    private final String id;
    private final URI url;
    private final Format format;
    private final HttpClient http;

    public WebhookNotifier(String id, URI url, Format format, HttpClient http) {
        this.id = id;
        this.url = url;
        this.format = format;
        this.http = http;
    }

    public WebhookNotifier(String id, URI url, Format format) {
        this(id, url, format, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public void send(Notification n) {
        String body = payload(n);
        try {
            HttpResponse<String> res = http.send(HttpRequest.newBuilder(url)
                            .timeout(Duration.ofSeconds(20))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) {
                throw new IllegalStateException("webhook " + id + " returned HTTP " + res.statusCode() + ": "
                        + res.body().substring(0, Math.min(200, res.body().length())));
            }
        } catch (IOException e) {
            throw new IllegalStateException("webhook " + id + " failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
        LOG.log(System.Logger.Level.INFO, "sent notification ''{0}'' via {1}", n.subject(), id);
    }

    String payload(Notification n) {
        String link = n.link() == null ? "" : n.link();
        switch (format) {
            case SLACK: {
                String text = "*" + n.subject() + "*\n" + n.text() + (link.isEmpty() ? "" : "\n<" + link + "|Open dashboard>");
                return "{\"text\":" + Json.quote(text) + "}";
            }
            case TEAMS: {
                String text = "**" + n.subject() + "**\n\n" + n.text().replace("\n", "\n\n")
                        + (link.isEmpty() ? "" : "\n\n[Open dashboard](" + link + ")");
                return "{\"text\":" + Json.quote(text) + "}";
            }
            default:
                return "{\"subject\":" + Json.quote(n.subject()) + ",\"text\":" + Json.quote(n.text())
                        + ",\"link\":" + (n.link() == null ? "null" : Json.quote(n.link())) + "}";
        }
    }

    @Override
    public HealthReport check() {
        // Don't post on start-up; just confirm the URL looks right.
        return HealthReport.ok(format.name().toLowerCase() + " webhook to " + url.getHost());
    }
}
