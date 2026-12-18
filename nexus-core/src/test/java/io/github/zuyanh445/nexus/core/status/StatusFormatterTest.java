package io.github.zuyanh445.nexus.core.status;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.zuyanh445.nexus.paper.IntegrationState;
import io.github.zuyanh445.nexus.paper.PaperPlatformInfo;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StatusFormatterTest {

    @Test
    void formatsStatusLinesInStableOrder() {
        Map<String, IntegrationState> integrations = new LinkedHashMap<>();
        integrations.put("MythicMobs", IntegrationState.ABSENT);
        integrations.put("MMOItems", IntegrationState.DISABLED);
        StatusInfo info = new StatusInfo(
                "0.1.0-SNAPSHOT",
                "0.1.0",
                new PaperPlatformInfo("Paper", "git-Paper-277", "26.3"),
                "nexus-core 0.1.0-SNAPSHOT; metadata valid",
                "sqlite ready (schema v1)",
                integrations);

        assertEquals(List.of(
                "NexusCore 0.1.0-SNAPSHOT (Nexus API 0.1.0)",
                "Server: Paper git-Paper-277 (Minecraft 26.3)",
                "Modules: nexus-core 0.1.0-SNAPSHOT; metadata valid",
                "Optional integrations: MythicMobs: absent, MMOItems: disabled",
                "Storage: sqlite ready (schema v1)"), StatusFormatter.format(info));
    }

    @Test
    void formatsEmptyIntegrationMapAsNone() {
        StatusInfo info = new StatusInfo(
                "0.1.0-SNAPSHOT",
                "0.1.0",
                new PaperPlatformInfo("Paper", "version", "26.3"),
                "loading",
                "initializing",
                Map.of());
        assertEquals("Optional integrations: none", StatusFormatter.format(info).get(3));
    }
}
