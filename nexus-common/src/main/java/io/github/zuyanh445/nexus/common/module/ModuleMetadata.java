package io.github.zuyanh445.nexus.common.module;

import io.github.zuyanh445.nexus.common.version.SemanticVersion;
import io.github.zuyanh445.nexus.common.version.VersionRange;
import java.util.List;
import java.util.Objects;

/**
 * Validated metadata from a {@code nexus-module.yml} descriptor.
 *
 * <p>Lists are immutable. Module IDs use {@code [a-z][a-z0-9-]{0,63}}.
 * Metadata parsing does not use Paper APIs and does not enable any module.</p>
 */
public record ModuleMetadata(
        int schemaVersion,
        String id,
        SemanticVersion version,
        VersionRange nexusApi,
        List<String> requires,
        List<String> optional) {

    public ModuleMetadata {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(nexusApi, "nexusApi");
        requires = List.copyOf(Objects.requireNonNull(requires, "requires"));
        optional = List.copyOf(Objects.requireNonNull(optional, "optional"));
    }
}
