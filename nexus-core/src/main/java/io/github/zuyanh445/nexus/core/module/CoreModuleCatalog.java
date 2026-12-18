package io.github.zuyanh445.nexus.core.module;

import io.github.zuyanh445.nexus.common.module.ModuleDependencyValidator;
import io.github.zuyanh445.nexus.common.module.ModuleMetadata;
import io.github.zuyanh445.nexus.common.module.ModuleMetadataParser;
import io.github.zuyanh445.nexus.common.version.SemanticVersion;
import io.github.zuyanh445.nexus.core.io.BoundedIo;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * M0 module catalog.
 *
 * <p>M0 has no separate gameplay module JARs, so this catalog loads and
 * validates only the descriptor bundled with NexusCore. Later milestones add
 * descriptors from deployed module JARs. The parser and dependency validator
 * are reusable for that set.</p>
 */
public record CoreModuleCatalog(List<ModuleMetadata> modules, List<String> errors) {

    private static final String RESOURCE = "nexus-module.yml";

    public CoreModuleCatalog {
        modules = List.copyOf(modules);
        errors = List.copyOf(errors);
    }

    public boolean valid() {
        return errors.isEmpty();
    }

    /**
     * Loads the bundled descriptor from the classpath. Call this off the Paper
     * main thread when possible because it reads a JAR resource.
     */
    public static CoreModuleCatalog loadBundled(Class<?> anchor, SemanticVersion currentApiVersion) {
        try (InputStream input = anchor.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (input == null) {
                return new CoreModuleCatalog(List.of(), List.of("Missing bundled " + RESOURCE));
            }
            String yaml = BoundedIo.readUtf8(
                    input, ModuleMetadataParser.MAX_CODE_POINTS * 4, "bundled " + RESOURCE);
            ModuleMetadata metadata = ModuleMetadataParser.parse(yaml);
            List<String> errors = ModuleDependencyValidator.validate(List.of(metadata), currentApiVersion);
            return new CoreModuleCatalog(List.of(metadata), errors);
        } catch (IOException | RuntimeException error) {
            return new CoreModuleCatalog(List.of(),
                    List.of("Failed to validate bundled " + RESOURCE + ": " + error.getMessage()));
        }
    }
}
