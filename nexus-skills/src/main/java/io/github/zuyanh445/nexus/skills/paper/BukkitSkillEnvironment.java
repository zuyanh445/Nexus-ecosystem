package io.github.zuyanh445.nexus.skills.paper;

import io.github.zuyanh445.nexus.api.skills.SkillEnvironment;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillTarget;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Server;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Damageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Paper implementation of {@link SkillEnvironment}.
 *
 * <p>Every method verifies that it runs on the server thread and throws an
 * unchecked exception for unknown worlds, keys or unsupported target types.
 * The engine converts these exceptions into failed execution results.</p>
 */
public final class BukkitSkillEnvironment implements SkillEnvironment {

    private final Server server;

    public BukkitSkillEnvironment(Server server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    @Override
    public Optional<SkillTarget> findTarget(UUID id) {
        requireMainThread();
        Objects.requireNonNull(id, "id");
        Player player = server.getPlayer(id);
        Entity entity = player != null ? player : server.getEntity(id);
        if (entity == null || !entity.isValid()) {
            return Optional.empty();
        }
        return Optional.of(new BukkitSkillTarget(entity));
    }

    @Override
    public List<SkillTarget> nearbyTargets(
            SkillLocation center, double radius, int limit, boolean playersOnly, UUID excludeId) {
        requireMainThread();
        Objects.requireNonNull(center, "center");
        if (!(radius > 0.0) || limit < 1) {
            return List.of();
        }
        Location location = toLocation(center);
        Collection<Entity> nearby = toWorld(center.world()).getNearbyEntities(location, radius, radius, radius);
        List<Entity> filtered = new ArrayList<>();
        for (Entity entity : nearby) {
            if (!entity.isValid() || entity.getUniqueId().equals(excludeId)) {
                continue;
            }
            if (playersOnly && !(entity instanceof Player)) {
                continue;
            }
            filtered.add(entity);
        }
        filtered.sort(Comparator
                .comparingDouble((Entity entity) -> entity.getLocation().distanceSquared(location))
                .thenComparing(entity -> entity.getUniqueId().toString()));
        int count = Math.min(limit, filtered.size());
        List<SkillTarget> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            result.add(new BukkitSkillTarget(filtered.get(index)));
        }
        return List.copyOf(result);
    }

    @Override
    public void sendMessage(SkillTarget target, String message) {
        requireMainThread();
        Player player = requirePlayer(target);
        player.sendMessage(message);
    }

    @Override
    public void damage(SkillTarget target, double amount) {
        requireMainThread();
        requireLiving(target).damage(amount);
    }

    @Override
    public void heal(SkillTarget target, double amount) {
        requireMainThread();
        requireLiving(target).heal(amount);
    }

    @Override
    public void applyPotionEffect(SkillTarget target, String effect, int durationTicks, int amplifier) {
        requireMainThread();
        LivingEntity living = requireLiving(target);
        PotionEffectType type = Registry.EFFECT.get(namespacedKey(effect));
        if (type == null) {
            throw new IllegalArgumentException("Unknown potion effect '" + effect + "'");
        }
        living.addPotionEffect(new PotionEffect(type, durationTicks, amplifier));
    }

    @Override
    public void spawnParticle(
            SkillLocation location, String particle, int count,
            double offsetX, double offsetY, double offsetZ, double speed) {
        requireMainThread();
        Objects.requireNonNull(location, "location");
        Particle particleType;
        try {
            particleType = Particle.valueOf(particle.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Unknown particle '" + particle + "'");
        }
        toWorld(location.world()).spawnParticle(
                particleType, toLocation(location), count, offsetX, offsetY, offsetZ, speed);
    }

    @Override
    public void playSound(SkillLocation location, String sound, float volume, float pitch) {
        requireMainThread();
        Objects.requireNonNull(location, "location");
        Sound soundType = Registry.SOUNDS.get(namespacedKey(sound));
        if (soundType == null) {
            throw new IllegalArgumentException("Unknown sound '" + sound + "'");
        }
        toWorld(location.world()).playSound(toLocation(location), soundType, SoundCategory.PLAYERS, volume, pitch);
    }

    @Override
    public void teleport(SkillTarget target, SkillLocation destination) {
        requireMainThread();
        Objects.requireNonNull(destination, "destination");
        Entity entity = requireEntity(target);
        Location targetLocation = toLocation(destination);
        if (!entity.teleport(targetLocation)) {
            throw new IllegalStateException("Teleport failed for target " + target.id());
        }
    }

    private void requireMainThread() {
        if (!server.isPrimaryThread()) {
            throw new IllegalStateException("Skill environment access must run on the server thread");
        }
    }

    private World toWorld(String name) {
        World world = server.getWorld(name);
        if (world == null) {
            throw new IllegalArgumentException("Unknown world '" + name + "'");
        }
        return world;
    }

    private Location toLocation(SkillLocation location) {
        return new Location(
                toWorld(location.world()), location.x(), location.y(), location.z(),
                location.yaw(), location.pitch());
    }

    private static NamespacedKey namespacedKey(String name) {
        String normalized = name.indexOf(':') >= 0 ? name : "minecraft:" + name;
        NamespacedKey key = NamespacedKey.fromString(normalized);
        if (key == null) {
            throw new IllegalArgumentException("Invalid resource key '" + name + "'");
        }
        return key;
    }

    private static Entity requireEntity(SkillTarget target) {
        Objects.requireNonNull(target, "target");
        if (target instanceof BukkitSkillTarget bukkitTarget) {
            return bukkitTarget.entity();
        }
        throw new IllegalArgumentException("Target is not a Paper entity: " + target.id());
    }

    private static Player requirePlayer(SkillTarget target) {
        Entity entity = requireEntity(target);
        if (entity instanceof Player player) {
            return player;
        }
        throw new IllegalArgumentException("Target is not a player: " + target.id());
    }

    private static LivingEntity requireLiving(SkillTarget target) {
        Entity entity = requireEntity(target);
        if (entity instanceof LivingEntity living) {
            return living;
        }
        throw new IllegalArgumentException("Target is not a living entity: " + target.id());
    }
}
