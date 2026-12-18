package io.github.zuyanh445.nexus.core.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.common.module.ModuleMetadata;
import io.github.zuyanh445.nexus.common.version.SemanticVersion;
import org.junit.jupiter.api.Test;

class CoreModuleCatalogTest {

    @Test
    void bundledCoreDescriptorIsValidForCurrentApi() {
        CoreModuleCatalog catalog = CoreModuleCatalog.loadBundled(
                CoreModuleCatalogTest.class, SemanticVersion.parse("0.1.0"));
        assertTrue(catalog.valid(), catalog.errors()::toString);
        assertEquals(1, catalog.modules().size());
        ModuleMetadata core = catalog.modules().getFirst();
        assertEquals("nexus-core", core.id());
        assertEquals("0.1.0-SNAPSHOT", core.version().toString());
        assertTrue(core.nexusApi().matches(SemanticVersion.parse("0.1.0")));
    }

    @Test
    void bundledCoreDescriptorRejectsIncompatibleApi() {
        CoreModuleCatalog catalog = CoreModuleCatalog.loadBundled(
                CoreModuleCatalogTest.class, SemanticVersion.parse("0.2.0"));
        assertFalse(catalog.valid());
        assertTrue(catalog.errors().stream().anyMatch(error -> error.contains("requires Nexus API")));
    }
}
