package io.github.zuyanh445.nexus.combat.engine;

import io.github.zuyanh445.nexus.api.combat.DamageProfile;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Holds one immutable profile snapshot that is replaced atomically on reload. */
final class ProfileStore {

    private volatile Map<String, DamageProfile> snapshot =
            Map.of(DamageProfile.DEFAULT_ID, DamageProfile.DEFAULT);

    Map<String, DamageProfile> snapshot() {
        return snapshot;
    }

    Optional<DamageProfile> find(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(snapshot.get(id));
    }

    int size() {
        return snapshot.size();
    }

    void publish(Map<String, DamageProfile> profiles) {
        Map<String, DamageProfile> sorted = new TreeMap<>(profiles);
        snapshot = Collections.unmodifiableMap(sorted);
    }

    void reset() {
        snapshot = Map.of(DamageProfile.DEFAULT_ID, DamageProfile.DEFAULT);
    }
}
