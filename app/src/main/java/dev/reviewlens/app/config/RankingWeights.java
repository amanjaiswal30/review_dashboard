package dev.reviewlens.app.config;

/** Weights for queue priority = hours waiting x risk weight. Set under {@code ranking:} in the config file. */
public record RankingWeights(double weightCritical, double weightHigh, int largeDiffLines,
                             double weightLargeDiff, double weightCiFailing) {

    public static RankingWeights defaults() {
        return new RankingWeights(3, 2, 400, 1, 1);
    }
}
