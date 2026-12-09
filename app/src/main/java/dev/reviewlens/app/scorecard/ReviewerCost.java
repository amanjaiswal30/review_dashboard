package dev.reviewlens.app.scorecard;

import dev.reviewlens.core.config.PluginConfig;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Optional {@code cost: { monthly: 300, currency: USD }} on a reviewer's config block. */
public record ReviewerCost(double monthly, String currency) {

    public static Map<String, ReviewerCost> fromReviewers(List<PluginConfig> reviewers) {
        Map<String, ReviewerCost> out = new HashMap<>();
        for (PluginConfig r : reviewers) {
            PluginConfig cost = r.section("cost");
            if (!cost.has("monthly")) {
                continue;
            }
            try {
                out.put(r.id(), new ReviewerCost(Double.parseDouble(cost.string("monthly")), cost.string("currency", "USD")));
            } catch (NumberFormatException e) {
                throw r.error("'cost.monthly' must be a number");
            }
        }
        return out;
    }

    /** Cost over a window of {@code days}, pro-rated from the monthly figure (30-day month). */
    public double forDays(int days) {
        return Math.round(monthly * days / 30.0 * 100.0) / 100.0;
    }

    /** Cost per useful finding (fixed + escaped), or null when there were none. */
    public Double perUseful(int days, long useful) {
        return useful == 0 ? null : Math.round(forDays(days) / useful * 100.0) / 100.0;
    }
}
