package io.github.zuyanh445.nexus.skills.support;

import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillTarget;
import java.util.Objects;
import java.util.UUID;

/** Mutable fake target for engine tests. */
public final class FakeTarget implements SkillTarget {

    private final UUID id;
    private final String name;
    private final boolean player;
    private final boolean living;
    private boolean valid = true;
    private boolean alive = true;
    private double health;
    private SkillLocation location;

    public FakeTarget(String name, boolean player, boolean living, SkillLocation location) {
        this.id = UUID.nameUUIDFromBytes(("target:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        this.name = Objects.requireNonNull(name, "name");
        this.player = player;
        this.living = living;
        this.health = living ? 20.0 : 0.0;
        this.location = Objects.requireNonNull(location, "location");
    }

    public FakeTarget health(double newHealth) {
        this.health = newHealth;
        return this;
    }

    public FakeTarget invalid() {
        this.valid = false;
        this.alive = false;
        return this;
    }

    public boolean living() {
        return living;
    }

    public void setHealth(double newHealth) {
        this.health = Math.max(0.0, newHealth);
        if (this.health <= 0.0) {
            this.alive = false;
        }
    }

    public void setLocation(SkillLocation newLocation) {
        this.location = Objects.requireNonNull(newLocation, "newLocation");
    }

    @Override
    public UUID id() {
        return id;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public boolean isPlayer() {
        return player;
    }

    @Override
    public boolean isValid() {
        return valid;
    }

    @Override
    public boolean isAlive() {
        return valid && alive;
    }

    @Override
    public double health() {
        return health;
    }

    @Override
    public SkillLocation location() {
        return location;
    }
}
