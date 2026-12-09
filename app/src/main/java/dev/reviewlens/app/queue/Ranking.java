package dev.reviewlens.app.queue;

import dev.reviewlens.app.config.RankingWeights;

import java.util.ArrayList;
import java.util.List;

/**
 * Queue priority = hours waiting x risk weight. Pure and explainable: every factor that raised the
 * weight is returned so the UI can show why a PR ranks where it does.
 */
public final class Ranking {

    private Ranking() {}

    public record Inputs(double hoursWaiting, long openCritical, long openHigh, int changedLines, String ciState) {}

    public record Result(double weight, double priority, List<String> factors) {}

    public static Result score(Inputs in, RankingWeights w) {
        double weight = 1.0;
        List<String> factors = new ArrayList<>();
        if (in.openCritical() > 0) {
            weight += w.weightCritical() * in.openCritical();
            factors.add(in.openCritical() + " critical AI comment" + (in.openCritical() > 1 ? "s" : "") + " unanswered");
        }
        if (in.openHigh() > 0) {
            weight += w.weightHigh() * in.openHigh();
            factors.add(in.openHigh() + " high-severity AI comment" + (in.openHigh() > 1 ? "s" : "") + " unanswered");
        }
        if (in.changedLines() > w.largeDiffLines()) {
            weight += w.weightLargeDiff();
            factors.add("large change (" + in.changedLines() + " lines)");
        }
        if ("FAILURE".equals(in.ciState())) {
            weight += w.weightCiFailing();
            factors.add("tests failing");
        }
        double hours = Math.max(0, in.hoursWaiting());
        return new Result(weight, hours * weight, List.copyOf(factors));
    }
}
