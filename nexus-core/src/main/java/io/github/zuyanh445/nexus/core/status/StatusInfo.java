package io.github.zuyanh445.nexus.core.status;

import io.github.zuyanh445.nexus.paper.IntegrationState;
import io.github.zuyanh445.nexus.paper.PaperPlatformInfo;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Immutable snapshot used to format {@code /nexus status} output. */
public record StatusInfo(
        String coreVersion,
        String apiVersion,
        PaperPlatformInfo platform,
        String modulesSummary,
        String storageSummary,
        Map<String, IntegrationState> integrations) {

    public StatusInfo {
        Objects.requireNonNull(coreVersion, "coreVersion");
        Objects.requireNonNull(apiVersion, "apiVersion");
        Objects.requireNonNull(platform, "platform");
        Objects.requireNonNull(modulesSummary, "modulesSummary");
        Objects.requireNonNull(storageSummary, "storageSummary");
        Objects.requireNonNull(integrations, "integrations");
        integrations = Collections.unmodifiableMap(new LinkedHashMap<>(integrations));
    }
}
