package io.github.zuyanh445.nexus.skills.paper;

import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillTarget;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Damageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/** Live Paper entity wrapper; all methods require the server thread. */
final class BukkitSkillTarget implements SkillTarget {

    private final Entity entity;

    BukkitSkillTarget(Entity entity) {
        this.entity = Objects.requireNonNull(entity, "entity");
    }

    Entity entity() {
        return entity;
    }

    @Override
    public UUID id() {
        return entity.getUniqueId();
    }

    @Override
    public String name() {
        if (entity instanceof Player player) {
            return player.getName();
        }
        return entity.getType().name();
    }

    @Override
    public boolean isPlayer() {
        return entity instanceof Player;
    }

    @Override
    public boolean isValid() {
        return entity.isValid();
    }

    @Override
    public boolean isAlive() {
        return entity.isValid() && !entity.isDead();
    }

    @Override
    public double health() {
        if (entity instanceof Damageable damageable) {
            return damageable.getHealth();
        }
        return 0.0;
    }

    @Override
    public SkillLocation location() {
        Location location = entity.getLocation();
        World world = location.getWorld();
        if (world == null) {
            throw new IllegalStateException("Target has no world: " + entity.getUniqueId());
        }
        return new SkillLocation(
                world.getName(), location.getX(), location.getY(), location.getZ(),
                location.getYaw(), location.getPitch());
    }
}
