package dev.reviewlens.core.config;

/** Thrown when a plugin's config block is missing a key or has a wrong value. */
public class PluginConfigException extends RuntimeException {

    public PluginConfigException(String pluginId, String message) {
        super("plugin '" + pluginId + "': " + message);
    }

    public PluginConfigException(String pluginId, String message, Throwable cause) {
        super("plugin '" + pluginId + "': " + message, cause);
    }
}
