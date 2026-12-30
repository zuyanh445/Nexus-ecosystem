package io.github.zuyanh445.nexus.mobs.engine;

import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Holds one immutable mob definition snapshot that is replaced atomically on reload. */
final class MobCatalogStore {

    private volatile Map<String, MobDefinition> snapshot = Map.of();

    Map<String, MobDefinition> snapshot() {
        return snapshot;
    }

    Optional<MobDefinition> find(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(snapshot.get(id));
    }

    List<MobDefinition> definitions() {
        return List.copyOf(snapshot.values());
    }

    int size() {
        return snapshot.size();
    }

    void publish(Map<String, MobDefinition> definitions) {
        snapshot = Collections.unmodifiableMap(new TreeMap<>(definitions));
    }

    void reset() {
        snapshot = Map.of();
    }
}
