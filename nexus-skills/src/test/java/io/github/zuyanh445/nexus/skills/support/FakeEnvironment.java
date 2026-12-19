package io.github.zuyanh445.nexus.skills.support;

import io.github.zuyanh445.nexus.api.skills.SkillEnvironment;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.api.skills.SkillTarget;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Recording fake Paper environment for engine tests. */
public final class FakeEnvironment implements SkillEnvironment {

    private final Map<UUID, FakeTarget> targets = new ConcurrentHashMap<>();
    private final List<String> calls = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger findTargetCalls = new AtomicInteger();

    public void add(FakeTarget target) {
        targets.put(target.id(), target);
    }

    public void remove(FakeTarget target) {
        targets.remove(target.id());
    }

    public List<String> calls() {
        synchronized (calls) {
            return List.copyOf(calls);
        }
    }

    public void clearCalls() {
        calls.clear();
    }

    public int findTargetCalls() {
        return findTargetCalls.get();
    }

    public void clearFindTargetCalls() {
        findTargetCalls.set(0);
    }

    @Override
    public Optional<SkillTarget> findTarget(UUID id) {
        findTargetCalls.incrementAndGet();
        FakeTarget target = targets.get(id);
        if (target == null || !target.isValid()) {
            return Optional.empty();
        }
        return Optional.of(target);
    }

    @Override
    public List<SkillTarget> nearbyTargets(
            SkillLocation center, double radius, int limit, boolean playersOnly, UUID excludeId) {
        List<FakeTarget> matches = new ArrayList<>();
        for (FakeTarget target : targets.values()) {
            if (!target.isValid() || target.id().equals(excludeId)) {
                continue;
            }
            if (playersOnly && !target.isPlayer()) {
                continue;
            }
            SkillLocation location = target.location();
            if (!location.world().equals(center.world())) {
                continue;
            }
            double dx = location.x() - center.x();
            double dy = location.y() - center.y();
            double dz = location.z() - center.z();
            if (dx * dx + dy * dy + dz * dz <= radius * radius) {
                matches.add(target);
            }
        }
        matches.sort(Comparator
                .comparingDouble((FakeTarget target) -> distanceSquared(target.location(), center))
                .thenComparing(target -> target.id().toString()));
        int count = Math.min(limit, matches.size());
        List<SkillTarget> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            result.add(matches.get(index));
        }
        return List.copyOf(result);
    }

    private static double distanceSquared(SkillLocation first, SkillLocation second) {
        double dx = first.x() - second.x();
        double dy = first.y() - second.y();
        double dz = first.z() - second.z();
        return dx * dx + dy * dy + dz * dz;
    }

    @Override
    public void sendMessage(SkillTarget target, String message) {
        FakeTarget fake = requireFake(target);
        if (!fake.isPlayer()) {
            throw new IllegalArgumentException("Target is not a player: " + target.id());
        }
        calls.add("message:" + target.name() + ":" + message);
    }

    @Override
    public void damage(SkillTarget target, double amount) {
        requireLiving(target);
        calls.add("damage:" + target.name() + ":" + amount);
        FakeTarget fake = requireFake(target);
        fake.setHealth(fake.health() - amount);
    }

    @Override
    public void heal(SkillTarget target, double amount) {
        requireLiving(target);
        calls.add("heal:" + target.name() + ":" + amount);
        FakeTarget fake = requireFake(target);
        fake.setHealth(Math.min(20.0, fake.health() + amount));
    }

    @Override
    public void applyPotionEffect(SkillTarget target, String effect, int durationTicks, int amplifier) {
        requireLiving(target);
        calls.add("potion:" + target.name() + ":" + effect + ":" + durationTicks + ":" + amplifier);
    }

    @Override
    public void spawnParticle(
            SkillLocation location, String particle, int count,
            double offsetX, double offsetY, double offsetZ, double speed) {
        calls.add("particle:" + particle + ":" + count + ":" + location.world()
                + ":" + location.x() + "," + location.y() + "," + location.z()
                + ":" + offsetX + "," + offsetY + "," + offsetZ + ":" + speed);
    }

    @Override
    public void playSound(SkillLocation location, String sound, float volume, float pitch) {
        calls.add("sound:" + sound + ":" + volume + ":" + pitch + ":" + location.world()
                + ":" + location.x() + "," + location.y() + "," + location.z());
    }

    @Override
    public void teleport(SkillTarget target, SkillLocation destination) {
        requireFake(target);
        calls.add("teleport:" + target.name() + ":" + destination.world()
                + ":" + destination.x() + "," + destination.y() + "," + destination.z());
        requireFake(target).setLocation(destination);
    }

    private static FakeTarget requireFake(SkillTarget target) {
        if (!(target instanceof FakeTarget fake)) {
            throw new IllegalArgumentException("Unknown fake target: " + target);
        }
        return fake;
    }

    private static void requireLiving(SkillTarget target) {
        FakeTarget fake = requireFake(target);
        if (!fake.living()) {
            throw new IllegalArgumentException("Target is not living: " + target.id());
        }
    }
}
