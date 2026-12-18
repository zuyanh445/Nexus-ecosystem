package io.github.zuyanh445.nexus.core.status;

import io.github.zuyanh445.nexus.paper.IntegrationState;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Formats immutable status snapshots as plain text lines. Pure Java, no Paper API. */
public final class StatusFormatter {

    private StatusFormatter() {
    }

    public static List<String> format(StatusInfo info) {
        Objects.requireNonNull(info, "info");
        List<String> lines = new ArrayList<>(5);
        lines.add("NexusCore " + info.coreVersion() + " (Nexus API " + info.apiVersion() + ")");
        lines.add("Server: " + info.platform().serverName() + " " + info.platform().serverVersion()
                + " (Minecraft " + info.platform().minecraftVersion() + ")");
        lines.add("Modules: " + info.modulesSummary());
        lines.add("Optional integrations: " + formatIntegrations(info.integrations()));
        lines.add("Storage: " + info.storageSummary());
        return List.copyOf(lines);
    }

    private static String formatIntegrations(Map<String, IntegrationState> integrations) {
        if (integrations.isEmpty()) {
            return "none";
        }
        return integrations.entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue().name().toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(", "));
    }
}
