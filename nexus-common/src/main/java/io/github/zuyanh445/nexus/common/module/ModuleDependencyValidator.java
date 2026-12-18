package io.github.zuyanh445.nexus.common.module;

import io.github.zuyanh445.nexus.common.version.SemanticVersion;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validates a set of module descriptors against each other and a Nexus API version.
 *
 * <p>Checks duplicate module IDs, Nexus API compatibility, missing required
 * dependencies and cycles across required and optional module dependencies.
 * Missing optional dependencies are allowed. This class is stateless and
 * independent of Paper. It does not enable modules or change load order.</p>
 */
public final class ModuleDependencyValidator {

    private ModuleDependencyValidator() {
    }

    /**
     * Validates descriptors.
     *
     * @param modules descriptors to validate
     * @param currentApiVersion running Nexus API version
     * @return immutable list of errors; empty means valid
     */
    public static List<String> validate(Collection<ModuleMetadata> modules, SemanticVersion currentApiVersion) {
        Objects.requireNonNull(modules, "modules");
        Objects.requireNonNull(currentApiVersion, "currentApiVersion");
        List<String> errors = new ArrayList<>();
        Map<String, ModuleMetadata> byId = new LinkedHashMap<>();
        for (ModuleMetadata module : modules) {
            Objects.requireNonNull(module, "module");
            if (byId.putIfAbsent(module.id(), module) != null) {
                errors.add("Duplicate module id: " + module.id());
            }
        }

        for (ModuleMetadata module : byId.values()) {
            if (!module.nexusApi().matches(currentApiVersion)) {
                errors.add("Module '" + module.id() + "' requires Nexus API " + module.nexusApi()
                        + " but current API is " + currentApiVersion);
            }
            for (String required : module.requires()) {
                if (!byId.containsKey(required)) {
                    errors.add("Module '" + module.id() + "' requires missing module '" + required + "'");
                }
            }
        }

        detectCycles(byId, errors);
        return List.copyOf(errors);
    }

    private static void detectCycles(Map<String, ModuleMetadata> byId, List<String> errors) {
        Map<String, VisitState> states = new HashMap<>();
        Deque<String> stack = new ArrayDeque<>();
        Set<String> reported = new LinkedHashSet<>();
        for (String moduleId : byId.keySet()) {
            visit(moduleId, byId, states, stack, errors, reported);
        }
    }

    private static void visit(String moduleId, Map<String, ModuleMetadata> byId,
                              Map<String, VisitState> states, Deque<String> stack,
                              List<String> errors, Set<String> reported) {
        VisitState state = states.get(moduleId);
        if (state == VisitState.DONE) {
            return;
        }
        if (state == VisitState.VISITING) {
            List<String> cycle = new ArrayList<>();
            boolean insideCycle = false;
            for (String entry : stack) {
                if (entry.equals(moduleId)) {
                    insideCycle = true;
                }
                if (insideCycle) {
                    cycle.add(entry);
                }
            }
            cycle.add(moduleId);
            String message = "Circular module dependency: " + String.join(" -> ", cycle);
            if (reported.add(message)) {
                errors.add(message);
            }
            return;
        }

        states.put(moduleId, VisitState.VISITING);
        stack.addLast(moduleId);
        ModuleMetadata module = byId.get(moduleId);
        if (module != null) {
            for (String dependency : module.requires()) {
                if (byId.containsKey(dependency)) {
                    visit(dependency, byId, states, stack, errors, reported);
                }
            }
            for (String dependency : module.optional()) {
                if (byId.containsKey(dependency)) {
                    visit(dependency, byId, states, stack, errors, reported);
                }
            }
        }
        stack.removeLast();
        states.put(moduleId, VisitState.DONE);
    }

    private enum VisitState {
        VISITING,
        DONE
    }
}
