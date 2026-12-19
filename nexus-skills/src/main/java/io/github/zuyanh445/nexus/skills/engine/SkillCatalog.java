package io.github.zuyanh445.nexus.skills.engine;

import io.github.zuyanh445.nexus.api.skills.SkillDefinition;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable snapshot of loaded skills. */
public final class SkillCatalog {

    private static final SkillCatalog EMPTY = new SkillCatalog(List.of());

    private final List<CompiledSkill> compiled;
    private final Map<String, CompiledSkill> byId;
    private final List<SkillDefinition> definitions;

    public SkillCatalog(List<CompiledSkill> skills) {
        Objects.requireNonNull(skills, "skills");
        Map<String, CompiledSkill> map = new LinkedHashMap<>();
        for (CompiledSkill skill : skills) {
            Objects.requireNonNull(skill, "skill");
            if (map.putIfAbsent(skill.id(), skill) != null) {
                throw new IllegalArgumentException("Duplicate skill ID: " + skill.id());
            }
        }
        this.compiled = List.copyOf(skills);
        this.byId = Map.copyOf(map);
        this.definitions = this.compiled.stream().map(CompiledSkill::definition).toList();
    }

    public static SkillCatalog empty() {
        return EMPTY;
    }

    public CompiledSkill find(String id) {
        return byId.get(id);
    }

    public boolean contains(String id) {
        return byId.containsKey(id);
    }

    public List<SkillDefinition> definitions() {
        return definitions;
    }

    public List<CompiledSkill> compiled() {
        return compiled;
    }

    public int size() {
        return compiled.size();
    }
}
