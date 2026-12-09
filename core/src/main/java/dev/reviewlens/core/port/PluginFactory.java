package dev.reviewlens.core.port;

import dev.reviewlens.core.config.PluginConfig;

/**
 * Creates one kind of plugin from its config block. Registered through
 * {@code META-INF/services/dev.reviewlens.core.port.PluginFactory} so that dropping a JAR on the
 * classpath is enough to make a new {@code type} available.
 *
 * @param <T> the port this factory produces (SourceConnector, ReviewerAdapter, Notifier)
 */
public interface PluginFactory<T extends Plugin> {

    /** The value of {@code type:} in the config file, e.g. "github" or "comment-pattern". */
    String type();

    /** Which port this factory implements. */
    Class<T> port();

    /** Build the plugin. Throw {@link dev.reviewlens.core.config.PluginConfigException} for bad config. */
    T create(PluginConfig config);
}
