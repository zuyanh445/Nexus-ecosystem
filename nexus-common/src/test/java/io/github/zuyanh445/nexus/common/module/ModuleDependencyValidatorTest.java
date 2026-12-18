package io.github.zuyanh445.nexus.common.module;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.common.version.SemanticVersion;
import io.github.zuyanh445.nexus.common.version.VersionRange;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModuleDependencyValidatorTest {

    private static final SemanticVersion API_010 = SemanticVersion.parse("0.1.0");

    @Test
    void acceptsValidDependencyGraph() {
        List<ModuleMetadata> modules = List.of(
                module("nexus-core", ">=0.1.0 <0.2.0", List.of(), List.of()),
                module("nexus-skills", ">=0.1.0 <0.2.0", List.of("nexus-core"), List.of()),
                module("nexus-combat", ">=0.1.0 <0.2.0", List.of("nexus-core"), List.of("nexus-skills")));
        List<String> errors = ModuleDependencyValidator.validate(modules, API_010);
        assertTrue(errors.isEmpty(), errors::toString);
    }

    @Test
    void allowsMissingOptionalDependency() {
        List<ModuleMetadata> modules = List.of(
                module("nexus-core", ">=0.1.0 <0.2.0", List.of(), List.of()),
                module("nexus-mobs", ">=0.1.0 <0.2.0", List.of("nexus-core"), List.of("nexus-skills")));
        assertTrue(ModuleDependencyValidator.validate(modules, API_010).isEmpty());
    }

    @Test
    void reportsMissingRequiredDependency() {
        List<ModuleMetadata> modules = List.of(
                module("nexus-skills", ">=0.1.0 <0.2.0", List.of("nexus-core"), List.of()));
        List<String> errors = ModuleDependencyValidator.validate(modules, API_010);
        assertEquals(1, errors.size());
        assertTrue(errors.getFirst().contains("requires missing module 'nexus-core'"));
    }

    @Test
    void reportsIncompatibleApiRange() {
        List<ModuleMetadata> modules = List.of(
                module("nexus-skills", ">=0.2.0 <0.3.0", List.of(), List.of()));
        List<String> errors = ModuleDependencyValidator.validate(modules, API_010);
        assertEquals(1, errors.size());
        assertTrue(errors.getFirst().contains("requires Nexus API"));
    }

    @Test
    void reportsDuplicateIds() {
        List<ModuleMetadata> modules = List.of(
                module("nexus-core", ">=0.1.0 <0.2.0", List.of(), List.of()),
                module("nexus-core", ">=0.1.0 <0.2.0", List.of(), List.of()));
        List<String> errors = ModuleDependencyValidator.validate(modules, API_010);
        assertTrue(errors.stream().anyMatch(error -> error.contains("Duplicate module id: nexus-core")));
    }

    @Test
    void detectsRequiredAndOptionalCycles() {
        List<ModuleMetadata> requiredCycle = List.of(
                module("nexus-a", ">=0.1.0 <0.2.0", List.of("nexus-b"), List.of()),
                module("nexus-b", ">=0.1.0 <0.2.0", List.of("nexus-a"), List.of()));
        List<String> requiredErrors = ModuleDependencyValidator.validate(requiredCycle, API_010);
        assertTrue(requiredErrors.stream().anyMatch(error -> error.contains("Circular module dependency")));

        List<ModuleMetadata> optionalCycle = List.of(
                module("nexus-a", ">=0.1.0 <0.2.0", List.of(), List.of("nexus-b")),
                module("nexus-b", ">=0.1.0 <0.2.0", List.of("nexus-a"), List.of()));
        List<String> optionalErrors = ModuleDependencyValidator.validate(optionalCycle, API_010);
        assertTrue(optionalErrors.stream().anyMatch(error -> error.contains("Circular module dependency")));
    }

    @Test
    void reportsSelfDependencyAsCycle() {
        List<ModuleMetadata> modules = List.of(
                module("nexus-a", ">=0.1.0 <0.2.0", List.of("nexus-a"), List.of()));
        List<String> errors = ModuleDependencyValidator.validate(modules, API_010);
        assertFalse(errors.isEmpty());
        assertTrue(errors.stream().anyMatch(error -> error.contains("Circular module dependency")));
    }

    private static ModuleMetadata module(String id, String apiRange, List<String> requires, List<String> optional) {
        return new ModuleMetadata(
                1,
                id,
                SemanticVersion.parse("0.1.0"),
                VersionRange.parse(apiRange),
                requires,
                optional);
    }
}
