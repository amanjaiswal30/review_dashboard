package dev.reviewlens.app.config;

import dev.reviewlens.core.config.PluginConfig;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** The parsed plug-and-play config file. Plugin blocks stay generic; each factory validates its own keys. */
public record ReviewLensConfig(
        Path file,
        Duration syncInterval,
        int backfillDays,
        List<PluginConfig> sources,
        List<PluginConfig> reviewers,
        List<PluginConfig> notifiers,
        RankingWeights ranking,
        List<String> dismissPhrases,
        EscapeSettings escapes,
        List<PluginConfig> gates,
        DigestSettings digest,
        List<PluginConfig> replayers) {
}
