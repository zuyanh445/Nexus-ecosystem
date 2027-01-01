package io.github.zuyanh445.nexus.mobs.paper;

import io.github.zuyanh445.nexus.api.mobs.BossPhase;
import io.github.zuyanh445.nexus.api.mobs.DropRandomSource;
import io.github.zuyanh445.nexus.api.mobs.DropRollResult;
import io.github.zuyanh445.nexus.api.mobs.DropTable;
import io.github.zuyanh445.nexus.api.mobs.DroppedItem;
import io.github.zuyanh445.nexus.api.mobs.MobAttribute;
import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobEquipmentSlot;
import io.github.zuyanh445.nexus.api.mobs.MobSpawnRequest;
import io.github.zuyanh445.nexus.api.skills.SkillLocation;
import io.github.zuyanh445.nexus.mobs.drops.DropTableRoller;
import io.github.zuyanh445.nexus.mobs.runtime.MobIdentity;
import io.github.zuyanh445.nexus.mobs.runtime.MobPlatform;
import io.github.zuyanh445.nexus.mobs.runtime.MobRuntimeRecord;
import io.github.zuyanh445.nexus.mobs.runtime.MobRuntimeService;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Paper implementation of {@link MobPlatform}.
 *
 * <p>All world, entity and player work runs through Paper's schedulers on the
 * thread that owns the relevant location, entity or global region. Spawning
 * validates world, world height, world border, chunk state and entity type
 * before creation. Identity is stored only in the entity's PersistentDataContainer
 * with keys in the NexusMobs plugin namespace: {@code mob_definition} (string),
 * {@code mob_instance} (string UUID) and {@code mob_schema_version} (integer).
 * Display name, attributes and equipment are initialized on the entity thread;
 * any failure removes the partially created entity before the callback fails.</p>
 *
 * <p>Runtime events are observed without changing unrelated entities. Entity
 * death claims the runtime record exactly once (for death trigger dispatch and
 * one bounded drop-table roll), external removal cleans stale records without
 * removing other entities, and boss health changes are evaluated from predicted
 * remaining health after non-cancelled damage. Boss bars are shown to at most
 * {@link #MAX_BOSS_BAR_VIEWERS} nearby players and hidden on death, removal,
 * despawn and shutdown.</p>
 */
public final class PaperMobPlatform implements MobPlatform, Listener {

    /** Maximum players shown one boss bar. */
    public static final int MAX_BOSS_BAR_VIEWERS = 32;
    /** Boss bar audience radius in blocks. */
    public static final double BOSS_BAR_RADIUS = 48.0;

    private final Plugin plugin;
    private final Server server;
    private final Logger logger;
    private final NamespacedKey keyDefinition;
    private final NamespacedKey keyInstance;
    private final NamespacedKey keySchemaVersion;
    private final Set<ScheduledTask> tasks = ConcurrentHashMap.newKeySet();
    private final Map<UUID, BossBarState> bossBars = new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile MobRuntimeService service;

    public PaperMobPlatform(Plugin plugin, Logger logger) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.server = Objects.requireNonNull(plugin.getServer(), "server");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.keyDefinition = new NamespacedKey(plugin, "mob_definition");
        this.keyInstance = new NamespacedKey(plugin, "mob_instance");
        this.keySchemaVersion = new NamespacedKey(plugin, "mob_schema_version");
    }

    /** Binds the runtime service and registers Paper event listeners. */
    public void bind(MobRuntimeService runtimeService) {
        Objects.requireNonNull(runtimeService, "runtimeService");
        if (closed.get()) {
            throw new IllegalStateException("NexusMobs platform is closed");
        }
        if (service != null) {
            throw new IllegalStateException("NexusMobs platform is already bound");
        }
        service = runtimeService;
        server.getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public void scheduleSpawn(
            MobDefinition definition,
            MobIdentity identity,
            MobSpawnRequest request,
            SpawnCallback callback) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(callback, "callback");
        if (closed.get()) {
            callback.failed("NexusMobs is disabled");
            return;
        }
        SpawnState state = new SpawnState();
        try {
            ScheduledTask global = server.getGlobalRegionScheduler().run(plugin, task -> {
                untrack(task);
                if (closed.get()) {
                    completeFailed(state, callback, "NexusMobs is disabled");
                    return;
                }
                prepareSpawn(definition, identity, request, callback, state);
            });
            if (global == null) {
                completeFailed(state, callback, "Global region scheduler rejected mob spawn");
                return;
            }
            track(global);
        } catch (RuntimeException error) {
            completeFailed(state, callback, "Failed to schedule mob spawn: " + message(error));
        }
    }

    private void prepareSpawn(
            MobDefinition definition,
            MobIdentity identity,
            MobSpawnRequest request,
            SpawnCallback callback,
            SpawnState state) {
        World world = server.getWorld(request.world());
        if (world == null) {
            completeRejected(state, callback, "Unknown world '" + request.world() + "'");
            return;
        }
        NamespacedKey typeKey = NamespacedKey.fromString(definition.entityType());
        EntityType entityType = typeKey == null ? null : Registry.ENTITY_TYPE.get(typeKey);
        if (entityType == null
                || !entityType.isSpawnable()
                || entityType.getEntityClass() == null
                || !LivingEntity.class.isAssignableFrom(entityType.getEntityClass())) {
            completeRejected(state, callback,
                    "Unsupported entity type '" + definition.entityType() + "'");
            return;
        }
        if (request.y() < world.getMinHeight() || request.y() > world.getMaxHeight()) {
            completeRejected(state, callback,
                    "Y coordinate is outside world height limits");
            return;
        }
        Location location = new Location(
                world, request.x(), request.y(), request.z(), request.yaw(), request.pitch());
        if (!world.getWorldBorder().isInside(location)) {
            completeRejected(state, callback, "Location is outside the world border");
            return;
        }
        if (!world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
            completeRejected(state, callback, "Chunk at the spawn location is not loaded");
            return;
        }
        try {
            ScheduledTask region = server.getRegionScheduler().run(plugin, location, task -> {
                untrack(task);
                if (closed.get()) {
                    completeFailed(state, callback, "NexusMobs is disabled");
                    return;
                }
                spawnEntity(definition, identity, location, entityType, callback, state);
            });
            if (region == null) {
                completeFailed(state, callback, "Region scheduler rejected mob spawn");
                return;
            }
            track(region);
        } catch (RuntimeException error) {
            completeFailed(state, callback, "Failed to schedule mob spawn: " + message(error));
        }
    }

    private void spawnEntity(
            MobDefinition definition,
            MobIdentity identity,
            Location location,
            EntityType entityType,
            SpawnCallback callback,
            SpawnState state) {
        World world = location.getWorld();
        if (world == null
                || !world.isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
            completeRejected(state, callback, "Chunk at the spawn location is no longer loaded");
            return;
        }
        Entity entity;
        try {
            entity = world.spawnEntity(location, entityType, false);
        } catch (RuntimeException error) {
            completeFailed(state, callback, "Failed to spawn mob entity: " + message(error));
            return;
        }
        if (entity == null) {
            completeFailed(state, callback, "Server did not create the mob entity");
            return;
        }
        if (!(entity instanceof LivingEntity living)) {
            removeEntitySafely(entity);
            completeFailed(state, callback, "Spawned entity is not a living entity");
            return;
        }
        try {
            initialize(living, definition, identity);
        } catch (RuntimeException error) {
            removeEntitySafely(living);
            completeFailed(state, callback, "Mob initialization failed: " + message(error));
            return;
        }
        if (!living.isValid() || living.isDead()) {
            removeEntitySafely(living);
            completeFailed(state, callback, "Mob entity became invalid during initialization");
            return;
        }
        if (closed.get()) {
            removeEntitySafely(living);
            completeFailed(state, callback, "NexusMobs is disabled");
            return;
        }
        completeReady(state, callback, living.getUniqueId());
    }

    private void initialize(LivingEntity living, MobDefinition definition, MobIdentity identity) {
        PersistentDataContainer pdc = living.getPersistentDataContainer();
        pdc.set(keyDefinition, PersistentDataType.STRING, definition.id());
        pdc.set(keyInstance, PersistentDataType.STRING, identity.instanceId().toString());
        pdc.set(keySchemaVersion, PersistentDataType.INTEGER, MobIdentity.SCHEMA_VERSION);

        for (Map.Entry<MobAttribute, Double> entry : definition.attributes().entrySet()) {
            Attribute attribute = toPaperAttribute(entry.getKey());
            AttributeInstance instance = living.getAttribute(attribute);
            if (instance == null) {
                throw new IllegalStateException("Attribute '" + entry.getKey().id()
                        + "' is not supported by entity type '" + definition.entityType() + "'");
            }
            double value = entry.getValue();
            if (!Double.isFinite(value)) {
                throw new IllegalStateException("Attribute '" + entry.getKey().id()
                        + "' value must be finite");
            }
            instance.setBaseValue(value);
        }
        AttributeInstance maxHealthInstance = living.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealthInstance == null) {
            throw new IllegalStateException("Entity does not expose the maximum health attribute");
        }
        double maxHealth = maxHealthInstance.getValue();
        if (!Double.isFinite(maxHealth) || maxHealth <= 0.0) {
            throw new IllegalStateException("Entity has invalid maximum health");
        }
        living.setHealth(maxHealth);

        if (definition.displayName() != null) {
            living.customName(Component.text(definition.displayName()));
            living.setCustomNameVisible(true);
        }

        EntityEquipment equipment = living.getEquipment();
        for (Map.Entry<MobEquipmentSlot, String> entry : definition.equipment().entrySet()) {
            if (equipment == null) {
                throw new IllegalStateException("Entity type '" + definition.entityType()
                        + "' does not support equipment");
            }
            EquipmentSlot slot = toPaperSlot(entry.getKey());
            NamespacedKey itemKey = NamespacedKey.fromString(entry.getValue());
            Material material = itemKey == null ? null : Registry.MATERIAL.get(itemKey);
            if (material == null || !material.isItem()) {
                throw new IllegalArgumentException("Unknown item '" + entry.getValue()
                        + "' for equipment slot '" + slot.name().toLowerCase(Locale.ROOT) + "'");
            }
            equipment.setItem(slot, new ItemStack(material), true);
        }

        if (!definition.id().equals(pdc.get(keyDefinition, PersistentDataType.STRING))
                || !identity.instanceId().toString()
                        .equals(pdc.get(keyInstance, PersistentDataType.STRING))
                || !Integer.valueOf(MobIdentity.SCHEMA_VERSION)
                        .equals(pdc.get(keySchemaVersion, PersistentDataType.INTEGER))) {
            throw new IllegalStateException("Persistent identity verification failed");
        }
    }

    @Override
    public void scheduleDespawn(UUID entityId, MobIdentity expectedIdentity, Completion completion) {
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(expectedIdentity, "expectedIdentity");
        Objects.requireNonNull(completion, "completion");
        if (closed.get()) {
            removeBossBar(entityId);
            completion.completed(false, "NexusMobs is disabled");
            return;
        }
        AtomicBoolean done = new AtomicBoolean();
        Completion once = (success, reason) -> {
            if (done.compareAndSet(false, true)) {
                completion.completed(success, reason);
            }
        };
        try {
            ScheduledTask global = server.getGlobalRegionScheduler().run(plugin, task -> {
                untrack(task);
                if (closed.get()) {
                    once.completed(false, "NexusMobs is disabled");
                    return;
                }
                Entity entity;
                try {
                    entity = server.getEntity(entityId);
                } catch (RuntimeException error) {
                    once.completed(false, "Failed to resolve entity: " + message(error));
                    return;
                }
                if (entity == null || !entity.isValid()) {
                    removeBossBar(entityId);
                    once.completed(true, "Entity was already removed");
                    return;
                }
                if (entity.isDead()) {
                    if (!removeEntityChecked(entity)) {
                        once.completed(false, "Failed to remove dead entity");
                        return;
                    }
                    removeBossBar(entityId);
                    once.completed(true, "Entity was already dead");
                    return;
                }
                if (!identityMatches(entity, expectedIdentity)) {
                    once.completed(false, "Entity identity does not match the runtime record");
                    return;
                }
                ScheduledTask entityTask;
                try {
                    entityTask = entity.getScheduler().run(plugin, scheduled -> {
                        untrack(scheduled);
                        if (closed.get()) {
                            once.completed(false, "NexusMobs is disabled");
                            return;
                        }
                        if (!entity.isValid()) {
                            removeBossBar(entityId);
                            once.completed(true, "Entity was removed before despawn");
                            return;
                        }
                        if (!identityMatches(entity, expectedIdentity)) {
                            once.completed(false,
                                    "Entity identity does not match the runtime record");
                            return;
                        }
                        if (!removeEntityChecked(entity)) {
                            once.completed(false, "Failed to remove mob entity");
                            return;
                        }
                        removeBossBar(entityId);
                        once.completed(true, "");
                    }, () -> {
                        removeBossBar(entityId);
                        once.completed(true, "Entity was removed before despawn");
                    });
                } catch (RuntimeException error) {
                    once.completed(false,
                            "Failed to schedule entity despawn: " + message(error));
                    return;
                }
                if (entityTask == null) {
                    once.completed(false, "Entity scheduler is retired");
                    return;
                }
                track(entityTask);
            });
            if (global == null) {
                once.completed(false, "Global region scheduler rejected despawn");
                return;
            }
            track(global);
        } catch (RuntimeException error) {
            once.completed(false, "Failed to schedule despawn: " + message(error));
        }
    }

    @Override
    public void discardEntity(UUID entityId, MobIdentity identity) {
        if (entityId == null || identity == null) {
            return;
        }
        removeOwnedNowOrScheduled(entityId, identity);
    }

    private void removeOwnedNowOrScheduled(UUID entityId, MobIdentity identity) {
        if (server.isPrimaryThread()) {
            removeOwnedNow(entityId, identity);
            return;
        }
        try {
            ScheduledTask task = server.getGlobalRegionScheduler().run(plugin, scheduled -> {
                untrack(scheduled);
                removeOwnedNow(entityId, identity);
            });
            track(task);
        } catch (RuntimeException error) {
            logger.log(Level.FINE, "NexusMobs failed to schedule owned entity removal", error);
        }
    }

    private void removeOwnedNow(UUID entityId, MobIdentity identity) {
        Entity entity;
        try {
            entity = server.getEntity(entityId);
        } catch (RuntimeException error) {
            return;
        }
        if (entity == null || !entity.isValid() || !identityMatches(entity, identity)) {
            return;
        }
        removeEntitySafely(entity);
    }

    @Override
    public void cleanupEntity(UUID entityId, MobIdentity identity) {
        if (entityId == null || identity == null) {
            return;
        }
        removeOwnedNowOrScheduled(entityId, identity);
    }

    @Override
    public void updateBossBar(
            UUID entityId, MobDefinition definition, double healthRatio, BossPhase phase) {
        if (closed.get() || entityId == null || definition == null || phase == null) {
            return;
        }
        if (!server.isPrimaryThread()) {
            try {
                ScheduledTask task = server.getGlobalRegionScheduler().run(plugin, scheduled -> {
                    untrack(scheduled);
                    updateBossBarNow(entityId, definition, healthRatio, phase);
                });
                track(task);
            } catch (RuntimeException error) {
                logger.log(Level.FINE, "NexusMobs failed to schedule boss bar update", error);
            }
            return;
        }
        updateBossBarNow(entityId, definition, healthRatio, phase);
    }

    private void updateBossBarNow(
            UUID entityId, MobDefinition definition, double healthRatio, BossPhase phase) {
        if (closed.get()) {
            return;
        }
        Entity entity;
        try {
            entity = server.getEntity(entityId);
        } catch (RuntimeException error) {
            return;
        }
        if (entity == null || !entity.isValid() || entity.isDead()) {
            removeBossBar(entityId);
            return;
        }
        String base = definition.displayName() != null
                ? definition.displayName()
                : definition.id();
        Component title = Component.text(
                base + (phase == BossPhase.PHASE_2 ? " - Phase 2" : " - Phase 1"));
        float progress = Double.isFinite(healthRatio)
                ? (float) Math.max(0.0, Math.min(1.0, healthRatio))
                : 1.0f;
        BossBarState state = bossBars.computeIfAbsent(entityId,
                id -> new BossBarState(
                        BossBar.bossBar(title, progress, BossBar.Color.RED, BossBar.Overlay.PROGRESS)));
        synchronized (state) {
            if (bossBars.get(entityId) != state) {
                return;
            }
            state.bar.name(title);
            state.bar.progress(progress);
            Set<UUID> desired = audience(entity);
            for (UUID viewerId : new ArrayList<>(state.viewers)) {
                if (!desired.contains(viewerId)) {
                    Player player = server.getPlayer(viewerId);
                    if (player != null) {
                        try {
                            player.hideBossBar(state.bar);
                        } catch (RuntimeException ignored) {
                            // Continue cleaning other viewers.
                        }
                    }
                    state.viewers.remove(viewerId);
                }
            }
            for (UUID viewerId : desired) {
                if (state.viewers.add(viewerId)) {
                    Player player = server.getPlayer(viewerId);
                    if (player != null) {
                        try {
                            player.showBossBar(state.bar);
                        } catch (RuntimeException ignored) {
                            state.viewers.remove(viewerId);
                        }
                    } else {
                        state.viewers.remove(viewerId);
                    }
                }
            }
        }
    }

    private Set<UUID> audience(Entity boss) {
        World world = boss.getWorld();
        Location origin = boss.getLocation();
        List<Player> players = new ArrayList<>(world.getPlayers());
        players.sort(Comparator
                .comparingDouble((Player player) -> safeDistanceSquared(player, origin))
                .thenComparing(player -> player.getUniqueId().toString()));
        Set<UUID> viewers = new LinkedHashSet<>();
        double maxDistanceSquared = BOSS_BAR_RADIUS * BOSS_BAR_RADIUS;
        for (Player player : players) {
            if (viewers.size() >= MAX_BOSS_BAR_VIEWERS) {
                break;
            }
            if (safeDistanceSquared(player, origin) <= maxDistanceSquared) {
                viewers.add(player.getUniqueId());
            }
        }
        return viewers;
    }

    private static double safeDistanceSquared(Player player, Location origin) {
        try {
            return player.getLocation().distanceSquared(origin);
        } catch (RuntimeException ignored) {
            // A player that changed world or disconnected must not abort audience refresh.
            return Double.POSITIVE_INFINITY;
        }
    }

    @Override
    public void removeBossBar(UUID entityId) {
        if (entityId == null) {
            return;
        }
        BossBarState state = bossBars.remove(entityId);
        if (state == null) {
            return;
        }
        synchronized (state) {
            for (UUID viewerId : state.viewers) {
                Player player = server.getPlayer(viewerId);
                if (player != null) {
                    try {
                        player.hideBossBar(state.bar);
                    } catch (RuntimeException ignored) {
                        // Continue hiding the bar from other viewers.
                    }
                }
            }
            state.viewers.clear();
        }
    }

    @Override
    public void removeAllBossBars() {
        for (UUID entityId : new ArrayList<>(bossBars.keySet())) {
            removeBossBar(entityId);
        }
    }

    /** Observes non-cancelled damage to tracked bosses and evaluates phase transitions. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        MobRuntimeService current = service;
        if (current == null) {
            return;
        }
        Entity entity = event.getEntity();
        UUID entityId = entity.getUniqueId();
        if (!current.isBossRuntime(entityId)) {
            return;
        }
        if (!(entity instanceof LivingEntity living) || !entity.isValid() || entity.isDead()) {
            return;
        }
        AttributeInstance maxHealthInstance = living.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealthInstance == null) {
            return;
        }
        double maxHealth = maxHealthInstance.getValue();
        if (!Double.isFinite(maxHealth) || maxHealth <= 0.0) {
            return;
        }
        double finalDamage = event.getFinalDamage();
        if (!Double.isFinite(finalDamage)) {
            return;
        }
        double remaining = living.getHealth() - finalDamage;
        if (!Double.isFinite(remaining) || remaining <= 0.0) {
            return;
        }
        double ratio = Math.max(0.0, Math.min(1.0, remaining / maxHealth));
        long tick = Math.max(0L, server.getCurrentTick());
        try {
            current.handleBossHealthChange(entityId, ratio, tick, skillLocation(entity.getLocation()));
        } catch (RuntimeException error) {
            logger.log(Level.FINE, "NexusMobs boss health evaluation failed for " + entityId, error);
        }
    }

    /**
     * Routes Nexus mob melee hits through NexusCombat when the optional
     * service is available. The original event is cancelled only when the
     * combat request was accepted, so NexusCombat remains the only damage path.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        MobRuntimeService current = service;
        if (current == null) {
            return;
        }
        if (!(event.getDamager() instanceof LivingEntity damager)) {
            return;
        }
        Entity target = event.getEntity();
        UUID damagerId = damager.getUniqueId();
        UUID targetId = target.getUniqueId();
        if (damagerId.equals(targetId) || !current.isRuntimeEntity(damagerId)) {
            return;
        }
        try {
            if (current.routeMobAttack(damagerId, targetId, event.getDamage())) {
                event.setCancelled(true);
            }
        } catch (RuntimeException error) {
            logger.log(Level.FINE, "NexusMobs combat bridge failed for " + damagerId, error);
        }
    }

    /** Claims one dead tracked mob for cleanup, death trigger dispatch and one drop roll. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityDeath(EntityDeathEvent event) {
        MobRuntimeService current = service;
        if (current == null) {
            return;
        }
        LivingEntity entity = event.getEntity();
        Optional<MobRuntimeRecord> claimed;
        try {
            claimed = current.claimDeath(entity.getUniqueId(), skillLocation(entity.getLocation()));
        } catch (RuntimeException error) {
            logger.log(Level.FINE, "NexusMobs death handling failed for "
                    + entity.getUniqueId(), error);
            return;
        }
        if (claimed.isEmpty()) {
            return;
        }
        rollDrops(entity, claimed.get().definition());
    }

    private void rollDrops(LivingEntity entity, MobDefinition definition) {
        DropTable table = definition.drops();
        if (table.isEmpty()) {
            return;
        }
        DropRollResult result;
        try {
            DropRandomSource random = () -> ThreadLocalRandom.current().nextDouble();
            result = DropTableRoller.roll(table, 1, random);
        } catch (RuntimeException error) {
            logger.log(Level.FINE, "NexusMobs drop roll failed for " + definition.id(), error);
            return;
        }
        Location location = entity.getLocation();
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        for (DroppedItem drop : result.drops()) {
            try {
                NamespacedKey key = NamespacedKey.fromString(drop.itemId());
                Material material = key == null ? null : Registry.MATERIAL.get(key);
                if (material == null || !material.isItem()) {
                    continue;
                }
                world.dropItemNaturally(location, new ItemStack(material, drop.quantity()));
            } catch (RuntimeException error) {
                logger.log(Level.FINE,
                        "NexusMobs failed to drop '" + drop.itemId() + "'", error);
            }
        }
    }

    /** Cleans runtime records for entities removed by unload, discard or external removal. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityRemove(EntityRemoveEvent event) {
        MobRuntimeService current = service;
        if (current == null || event.getCause() == EntityRemoveEvent.Cause.DEATH) {
            return;
        }
        try {
            current.handleExternalRemoval(event.getEntity().getUniqueId());
        } catch (RuntimeException error) {
            logger.log(Level.FINE, "NexusMobs external removal handling failed", error);
        }
    }

    /** Unregisters listeners, cancels pending tasks and removes boss bars. Idempotent. */
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        service = null;
        HandlerList.unregisterAll(this);
        for (ScheduledTask task : new ArrayList<>(tasks)) {
            tasks.remove(task);
            cancelQuietly(task);
        }
        removeAllBossBars();
    }

    private void track(ScheduledTask task) {
        if (task == null) {
            return;
        }
        if (closed.get()) {
            cancelQuietly(task);
            return;
        }
        tasks.add(task);
        if (closed.get()) {
            tasks.remove(task);
            cancelQuietly(task);
        }
    }

    private void untrack(ScheduledTask task) {
        if (task != null) {
            tasks.remove(task);
        }
    }

    private static void cancelQuietly(ScheduledTask task) {
        try {
            task.cancel();
        } catch (RuntimeException ignored) {
            // Cancellation during shutdown must continue cleaning other tasks.
        }
    }

    private boolean identityMatches(Entity entity, MobIdentity identity) {
        if (entity == null || identity == null) {
            return false;
        }
        try {
            PersistentDataContainer pdc = entity.getPersistentDataContainer();
            String definition = pdc.get(keyDefinition, PersistentDataType.STRING);
            String instance = pdc.get(keyInstance, PersistentDataType.STRING);
            Integer schema = pdc.get(keySchemaVersion, PersistentDataType.INTEGER);
            return identity.definitionId().equals(definition)
                    && identity.instanceId().toString().equals(instance)
                    && Integer.valueOf(MobIdentity.SCHEMA_VERSION).equals(schema);
        } catch (RuntimeException error) {
            return false;
        }
    }

    private static Attribute toPaperAttribute(MobAttribute attribute) {
        return switch (attribute) {
            case MAX_HEALTH -> Attribute.MAX_HEALTH;
            case MOVEMENT_SPEED -> Attribute.MOVEMENT_SPEED;
            case ATTACK_DAMAGE -> Attribute.ATTACK_DAMAGE;
            case ATTACK_SPEED -> Attribute.ATTACK_SPEED;
            case ARMOR -> Attribute.ARMOR;
            case ARMOR_TOUGHNESS -> Attribute.ARMOR_TOUGHNESS;
            case KNOCKBACK_RESISTANCE -> Attribute.KNOCKBACK_RESISTANCE;
            case FOLLOW_RANGE -> Attribute.FOLLOW_RANGE;
        };
    }

    private static EquipmentSlot toPaperSlot(MobEquipmentSlot slot) {
        return switch (slot) {
            case MAIN_HAND -> EquipmentSlot.HAND;
            case OFF_HAND -> EquipmentSlot.OFF_HAND;
            case HEAD -> EquipmentSlot.HEAD;
            case CHEST -> EquipmentSlot.CHEST;
            case LEGS -> EquipmentSlot.LEGS;
            case FEET -> EquipmentSlot.FEET;
        };
    }

    private static SkillLocation skillLocation(Location location) {
        World world = location.getWorld();
        if (world == null) {
            return null;
        }
        return new SkillLocation(
                world.getName(),
                location.x(), location.y(), location.z(),
                location.getYaw(), location.getPitch());
    }

    private static void removeEntitySafely(Entity entity) {
        try {
            if (entity != null && entity.isValid()) {
                entity.remove();
            }
        } catch (RuntimeException ignored) {
            // Cleanup must continue for remaining runtime state.
        }
    }

    private static boolean removeEntityChecked(Entity entity) {
        if (entity == null || !entity.isValid()) {
            return true;
        }
        try {
            entity.remove();
        } catch (RuntimeException error) {
            return false;
        }
        return !entity.isValid();
    }

    private static void completeReady(SpawnState state, SpawnCallback callback, UUID entityId) {
        if (state.finish()) {
            callback.ready(entityId);
        }
    }

    private static void completeRejected(SpawnState state, SpawnCallback callback, String reason) {
        if (state.finish()) {
            callback.rejected(reason);
        }
    }

    private static void completeFailed(SpawnState state, SpawnCallback callback, String reason) {
        if (state.finish()) {
            callback.failed(reason);
        }
    }

    private static String message(Throwable error) {
        String text = error.getMessage();
        return text == null || text.isBlank() ? error.getClass().getSimpleName() : text;
    }

    private static final class SpawnState {
        private final AtomicBoolean done = new AtomicBoolean();

        private boolean finish() {
            return done.compareAndSet(false, true);
        }
    }

    private static final class BossBarState {
        private final BossBar bar;
        private final Set<UUID> viewers = new HashSet<>();

        private BossBarState(BossBar bar) {
            this.bar = bar;
        }
    }
}
