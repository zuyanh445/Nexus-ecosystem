package io.github.zuyanh445.nexus.skills.config;

import io.github.zuyanh445.nexus.skills.engine.SkillCatalog;
import java.util.List;

/** Result of loading and validating a skills directory. */
public record SkillLoadOutcome(SkillCatalog catalog, List<String> errors) {

    public SkillLoadOutcome {
        errors = List.copyOf(errors);
    }

    public boolean success() {
        return errors.isEmpty() && catalog != null;
    }
}
