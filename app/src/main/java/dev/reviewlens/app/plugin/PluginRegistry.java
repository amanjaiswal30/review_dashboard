package dev.reviewlens.app.plugin;

import dev.reviewlens.app.config.ReviewLensConfig;
import dev.reviewlens.core.config.PluginConfig;
import dev.reviewlens.core.port.Gate;
import dev.reviewlens.core.port.ReplayableReviewer;
import dev.reviewlens.core.port.Notifier;
import dev.reviewlens.core.port.Plugin;
import dev.reviewlens.core.port.PluginFactory;
import dev.reviewlens.core.port.ReviewerAdapter;
import dev.reviewlens.core.port.SourceConnector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.TreeMap;

/**
 * Discovers every {@link PluginFactory} on the classpath (bundled modules and JARs added via
 * {@code loader.path}) and builds the plugins named in the config file. This is the only place
 * where a {@code type:} string is turned into code.
 */
@Component
public final class PluginRegistry {

    private static final Logger log = LoggerFactory.getLogger(PluginRegistry.class);

    private final Map<String, PluginFactory<?>> factories = new TreeMap<>();
    private final List<SourceConnector> sources;
    private final List<ReviewerAdapter> reviewers;
    private final List<Notifier> notifiers;
    private final List<Gate> gates;
    private final List<ReplayableReviewer> replayers;
    private final List<PluginInfo> infos = new ArrayList<>();

    public record PluginInfo(String port, String id, String type) {}

    @Autowired
    public PluginRegistry(ReviewLensConfig config) {
        this(config, discover());
    }

    PluginRegistry(ReviewLensConfig config, Collection<PluginFactory<?>> available) {
        for (PluginFactory<?> f : available) {
            String key = key(f.port(), f.type());
            PluginFactory<?> previous = factories.putIfAbsent(key, f);
            if (previous != null && previous.getClass() != f.getClass()) {
                throw new IllegalStateException("two plugins claim " + f.port().getSimpleName() + " type '" + f.type()
                        + "': " + previous.getClass().getName() + " and " + f.getClass().getName());
            }
        }
        this.sources = build(SourceConnector.class, config.sources());
        this.reviewers = build(ReviewerAdapter.class, config.reviewers());
        this.notifiers = build(Notifier.class, config.notifiers());
        this.gates = build(Gate.class, config.gates());
        this.replayers = build(ReplayableReviewer.class, config.replayers());
        log.info("Plugins ready: {} source(s), {} reviewer(s), {} notifier(s), {} gate(s); available types: {}",
                sources.size(), reviewers.size(), notifiers.size(), gates.size(), factories.keySet());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static List<PluginFactory<?>> discover() {
        List<PluginFactory<?>> out = new ArrayList<>();
        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        for (PluginFactory f : ServiceLoader.load(PluginFactory.class, cl)) {
            out.add(f);
        }
        return out;
    }

    private <T extends Plugin> List<T> build(Class<T> port, List<PluginConfig> configs) {
        List<T> out = new ArrayList<>();
        for (PluginConfig pc : configs) {
            PluginFactory<?> f = factories.get(key(port, pc.type()));
            if (f == null) {
                throw new IllegalStateException("plugin '" + pc.id() + "': unknown " + port.getSimpleName()
                        + " type '" + pc.type() + "'; available: " + availableTypes(port));
            }
            Plugin plugin = f.create(pc);
            if (!pc.id().equals(plugin.id())) {
                throw new IllegalStateException("plugin type '" + pc.type() + "' returned id '" + plugin.id()
                        + "' but config says '" + pc.id() + "'");
            }
            out.add(port.cast(plugin));
            infos.add(new PluginInfo(port.getSimpleName(), pc.id(), pc.type()));
        }
        return List.copyOf(out);
    }

    public List<String> availableTypes(Class<?> port) {
        String prefix = port.getSimpleName() + ":";
        return factories.keySet().stream().filter(k -> k.startsWith(prefix)).map(k -> k.substring(prefix.length())).toList();
    }

    public List<SourceConnector> sources() {
        return sources;
    }

    public List<ReviewerAdapter> reviewers() {
        return reviewers;
    }

    public List<Notifier> notifiers() {
        return notifiers;
    }

    public List<ReplayableReviewer> replayers() {
        return replayers;
    }

    public List<Gate> gates() {
        return gates;
    }

    public List<PluginInfo> configured() {
        return List.copyOf(infos);
    }

    private static String key(Class<?> port, String type) {
        return port.getSimpleName() + ":" + type;
    }
}
