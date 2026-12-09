package dev.reviewlens.plugins.reviewer.command;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.port.PluginFactory;
import dev.reviewlens.core.port.ReplayableReviewer;

import java.io.File;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * {@code type: command-replay}
 *
 * <pre>
 * replayers:
 *   - id: local-llm
 *     type: command-replay
 *     command: [python3, examples/replay/ollama_reviewer.py]
 *     env: { OLLAMA_MODEL: "qwen2.5-coder:7b" }
 *     timeout: 5m
 *     maxInputChars: 120000
 * </pre>
 */
public final class CommandReviewerFactory implements PluginFactory<ReplayableReviewer> {

    @Override
    public String type() {
        return "command-replay";
    }

    @Override
    public Class<ReplayableReviewer> port() {
        return ReplayableReviewer.class;
    }

    @Override
    public ReplayableReviewer create(PluginConfig config) {
        List<String> command = config.requiredStringList("command");
        Map<String, String> env = config.has("env") ? config.stringMap("env") : Map.of();
        String dir = config.string("workingDir", null);
        return new CommandReviewer(config.id(), command, env, dir == null ? null : new File(dir),
                config.duration("timeout", Duration.ofMinutes(5)), config.integer("maxInputChars", 120_000));
    }
}
