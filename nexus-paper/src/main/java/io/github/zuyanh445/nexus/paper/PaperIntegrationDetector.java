package io.github.zuyanh445.nexus.paper;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

/**
 * Detects optional plugins by their Paper plugin names.
 *
 * <p>This M0 check only reads the plugin state. It does not call third-party
 * APIs, add dependencies or enable plugins.</p>
 */
public final class PaperIntegrationDetector {

    private PaperIntegrationDetector() {
    }

    /** Returns a stable ordered snapshot of each requested plugin's state. */
    public static Map<String, IntegrationState> detect(PluginManager pluginManager, List<String> pluginNames) {
        Objects.requireNonNull(pluginManager, "pluginManager");
        Objects.requireNonNull(pluginNames, "pluginNames");
        Map<String, IntegrationState> states = new LinkedHashMap<>();
        for (String name : pluginNames) {
            Objects.requireNonNull(name, "plugin name");
            Plugin plugin = pluginManager.getPlugin(name);
            IntegrationState state;
            if (plugin == null) {
                state = IntegrationState.ABSENT;
            } else if (plugin.isEnabled()) {
                state = IntegrationState.ENABLED;
            } else {
                state = IntegrationState.DISABLED;
            }
            states.put(name, state);
        }
        return Collections.unmodifiableMap(states);
    }
}
