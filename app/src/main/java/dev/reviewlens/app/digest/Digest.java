package dev.reviewlens.app.digest;

import java.time.Instant;
import java.util.List;

/** What the daily digest says, as data (for the UI preview) and as text (for chat webhooks). */
public record Digest(Instant generatedAt, int slaHours, List<Item> waiting, List<Item> mergedWithFindings,
                     List<Item> escapes, List<String> scorecard, String subject, String text, String link) {

    public record Item(String repo, int number, String title, String url, String detail) {}

    public boolean isEmpty() {
        return waiting.isEmpty() && mergedWithFindings.isEmpty() && escapes.isEmpty();
    }
}
