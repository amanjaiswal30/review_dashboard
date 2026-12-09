package dev.reviewlens.plugins.notifier.log;

import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.port.Notifier;
import dev.reviewlens.core.port.PluginFactory;

/** {@code type: log} */
public final class LogNotifierFactory implements PluginFactory<Notifier> {

    @Override
    public String type() {
        return "log";
    }

    @Override
    public Class<Notifier> port() {
        return Notifier.class;
    }

    @Override
    public Notifier create(PluginConfig config) {
        return new LogNotifier(config.id());
    }
}
