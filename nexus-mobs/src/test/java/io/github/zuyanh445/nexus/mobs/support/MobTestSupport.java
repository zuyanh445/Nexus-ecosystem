package io.github.zuyanh445.nexus.mobs.support;

import io.github.zuyanh445.nexus.api.mobs.BossConfig;
import io.github.zuyanh445.nexus.api.mobs.DropTable;
import io.github.zuyanh445.nexus.api.mobs.MobAttribute;
import io.github.zuyanh445.nexus.api.mobs.MobDefinition;
import io.github.zuyanh445.nexus.api.mobs.MobEquipmentSlot;
import io.github.zuyanh445.nexus.mobs.runtime.MobPlatform;
import io.github.zuyanh445.nexus.mobs.runtime.MobRuntimeLimits;
import io.github.zuyanh445.nexus.mobs.runtime.MobRuntimeService;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Shared fixtures for NexusMobs runtime tests. */
public final class MobTestSupport {

    private MobTestSupport() {
    }

    public static Logger silentLogger() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        return logger;
    }

    public static MobDefinition mob(String id) {
        return new MobDefinition(
                1,
                id,
                "minecraft:zombie",
                "Test Mob",
                Map.of(MobAttribute.MAX_HEALTH, 30.0),
                Map.of(MobEquipmentSlot.MAIN_HAND, "minecraft:iron_sword"),
                DropTable.EMPTY,
                null);
    }

    public static MobDefinition boss(String id, double threshold) {
        return new MobDefinition(
                1,
                id,
                "minecraft:wither_skeleton",
                "Test Boss",
                Map.of(MobAttribute.MAX_HEALTH, 200.0, MobAttribute.ARMOR, 8.0),
                Map.of(),
                DropTable.EMPTY,
                new BossConfig(threshold, 40));
    }

    public static MobDefinition definition(
            String id,
            String entityType,
            String displayName,
            Map<MobAttribute, Double> attributes,
            Map<MobEquipmentSlot, String> equipment,
            DropTable drops,
            BossConfig boss) {
        return new MobDefinition(
                1, id, entityType, displayName, attributes, equipment, drops, boss);
    }

    public static MobRuntimeService service(
            io.github.zuyanh445.nexus.api.NexusApi api,
            Map<String, MobDefinition> definitions,
            MobPlatform platform,
            MobRuntimeLimits limits) {
        return new MobRuntimeService(
                api,
                id -> Optional.ofNullable(definitions.get(id)),
                platform,
                limits,
                silentLogger());
    }
}
