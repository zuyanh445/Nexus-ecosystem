package io.github.zuyanh445.nexus.api.mobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MobContractsTest {

    private static MobDefinition validDefinition() {
        Map<MobAttribute, Double> attributes = new HashMap<>();
        attributes.put(MobAttribute.MAX_HEALTH, 40.0);
        attributes.put(MobAttribute.ARMOR, 5.0);
        Map<MobEquipmentSlot, String> equipment = new HashMap<>();
        equipment.put(MobEquipmentSlot.MAIN_HAND, "minecraft:iron_sword");
        equipment.put(MobEquipmentSlot.HEAD, "minecraft:iron_helmet");
        List<DropEntry> entries = new ArrayList<>();
        entries.add(new DropEntry("example:bone", "minecraft:bone", 2.0, 1, 2));
        entries.add(new DropEntry("example:arrow", "minecraft:arrow", 1.0, 1, 4));
        return new MobDefinition(
                1,
                "example:bone_guard",
                "minecraft:skeleton",
                "Bone Guard",
                attributes,
                equipment,
                new DropTable(entries),
                new BossConfig(0.5, 20));
    }

    @Test
    void serviceKeyUsesNexusMobsIdentifierAndType() {
        assertEquals("nexus:mobs", MobsApi.SERVICE_KEY.id());
        assertEquals("nexus", MobsApi.SERVICE_KEY.namespace());
        assertEquals("mobs", MobsApi.SERVICE_KEY.key());
        assertEquals(MobsApi.class, MobsApi.SERVICE_KEY.type());
    }

    @Test
    void validDefinitionCopiesCollectionsSortsDropsAndIsImmutable() {
        Map<MobAttribute, Double> attributes = new HashMap<>();
        attributes.put(MobAttribute.MAX_HEALTH, 40.0);
        Map<MobEquipmentSlot, String> equipment = new HashMap<>();
        equipment.put(MobEquipmentSlot.MAIN_HAND, "minecraft:iron_sword");
        List<DropEntry> entries = new ArrayList<>();
        entries.add(new DropEntry("example:bone", "minecraft:bone", 2.0, 1, 2));
        entries.add(new DropEntry("example:arrow", "minecraft:arrow", 1.0, 1, 4));

        MobDefinition definition = new MobDefinition(
                1, "example:bone_guard", "minecraft:skeleton", "Bone Guard",
                attributes, equipment, new DropTable(entries), new BossConfig(0.5, 20));
        attributes.put(MobAttribute.MAX_HEALTH, 1.0);
        equipment.put(MobEquipmentSlot.HEAD, "minecraft:iron_helmet");
        entries.add(new DropEntry("example:extra", "minecraft:bone", 1.0, 1, 1));

        assertEquals(1, definition.schemaVersion());
        assertEquals("example:bone_guard", definition.id());
        assertEquals("minecraft:skeleton", definition.entityType());
        assertEquals("Bone Guard", definition.displayName());
        assertEquals(40.0, definition.attributes().get(MobAttribute.MAX_HEALTH));
        assertEquals(1, definition.attributes().size());
        assertEquals("minecraft:iron_sword", definition.equipment().get(MobEquipmentSlot.MAIN_HAND));
        assertEquals(1, definition.equipment().size());
        assertEquals(List.of("example:arrow", "example:bone"),
                definition.drops().entries().stream().map(DropEntry::id).toList());
        assertEquals(2, definition.drops().entries().size());
        assertEquals(new BossConfig(0.5, 20), definition.boss());

        assertThrows(UnsupportedOperationException.class,
                () -> definition.attributes().put(MobAttribute.ARMOR, 1.0));
        assertThrows(UnsupportedOperationException.class,
                () -> definition.equipment().put(MobEquipmentSlot.HEAD, "minecraft:iron_helmet"));
        assertThrows(UnsupportedOperationException.class,
                () -> definition.drops().entries().clear());

        MobDefinition minimal = new MobDefinition(
                1, "example:minimal", "minecraft:zombie", null,
                Map.of(), Map.of(), DropTable.EMPTY, null);
        assertNull(minimal.displayName());
        assertNull(minimal.boss());
        assertTrue(minimal.attributes().isEmpty());
        assertTrue(minimal.equipment().isEmpty());
        assertTrue(minimal.drops().isEmpty());
    }

    @Test
    void rejectsInvalidDefinitionValues() {
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                2, "example:test", "minecraft:zombie", null,
                Map.of(), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "Bad ID", "minecraft:zombie", null,
                Map.of(), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example", "minecraft:zombie", null,
                Map.of(), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "zombie", null,
                Map.of(), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:not_a_mob", null,
                Map.of(), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", " ",
                Map.of(), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", "a".repeat(65),
                Map.of(), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", "bad\u0007name",
                Map.of(), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", "bad\u00a7name",
                Map.of(), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", null,
                Map.of(MobAttribute.MAX_HEALTH, Double.NaN), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", null,
                Map.of(MobAttribute.MAX_HEALTH, 0.5), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", null,
                Map.of(MobAttribute.MAX_HEALTH, 1024.1), Map.of(), DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", null,
                Map.of(), Map.of(MobEquipmentSlot.MAIN_HAND, "example:sword"),
                DropTable.EMPTY, null));
        assertThrows(IllegalArgumentException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", null,
                Map.of(), Map.of(MobEquipmentSlot.MAIN_HAND, "minecraft:Bad"),
                DropTable.EMPTY, null));
        assertThrows(NullPointerException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", null,
                Map.of(), Map.of(), null, null));
        assertThrows(NullPointerException.class, () -> new MobDefinition(
                1, "example:test", "minecraft:zombie", null,
                null, Map.of(), DropTable.EMPTY, null));
    }

    @Test
    void exposesSupportedEntityTypesAttributesAndSlots() {
        assertTrue(MobDefinition.isSupportedEntityType("minecraft:zombie"));
        assertTrue(MobDefinition.isSupportedEntityType("minecraft:skeleton"));
        assertTrue(MobDefinition.isSupportedEntityType("minecraft:ender_dragon"));
        assertFalse(MobDefinition.isSupportedEntityType("minecraft:not_a_mob"));
        assertFalse(MobDefinition.isSupportedEntityType("zombie"));
        assertFalse(MobDefinition.isSupportedEntityType("example:zombie"));
        assertFalse(MobDefinition.isSupportedEntityType(null));
        assertTrue(MobDefinition.supportedEntityTypes().contains("minecraft:wither"));
        assertTrue(MobDefinition.supportedEntityTypes().stream()
                .allMatch(MobDefinition::isSupportedEntityType));
        assertEquals("minecraft:blaze", MobDefinition.supportedEntityTypes().iterator().next());

        assertEquals(8, MobAttribute.values().length);
        for (MobAttribute attribute : MobAttribute.values()) {
            assertTrue(attribute.accepts(attribute.minValue()), attribute.name());
            assertTrue(attribute.accepts(attribute.maxValue()), attribute.name());
            assertFalse(attribute.accepts(attribute.maxValue() + 1.0), attribute.name());
            assertEquals(Optional.of(attribute), MobAttribute.byId(attribute.id()));
        }
        assertTrue(MobAttribute.ARMOR.accepts(30.0));
        assertFalse(MobAttribute.ARMOR.accepts(30.0001));
        assertEquals(Optional.empty(), MobAttribute.byId("minecraft:luck"));

        assertEquals(6, MobEquipmentSlot.values().length);
        for (MobEquipmentSlot slot : MobEquipmentSlot.values()) {
            assertEquals(Optional.of(slot), MobEquipmentSlot.byId(slot.id()));
        }
        assertEquals(MobEquipmentSlot.MAIN_HAND, MobEquipmentSlot.byId("main-hand").orElseThrow());
        assertEquals(Optional.empty(), MobEquipmentSlot.byId("hat"));
        assertEquals(Optional.empty(), MobEquipmentSlot.byId(null));
    }

    @Test
    void bossConfigValidatesThresholdAndCooldown() {
        assertEquals(0.5, new BossConfig(0.5, 0).transitionThreshold());
        assertEquals(0, new BossConfig(0.5, 0).transitionCooldownTicks());
        new BossConfig(0.0001, BossConfig.MAX_COOLDOWN_TICKS);
        new BossConfig(0.9999, 1);
        assertThrows(IllegalArgumentException.class, () -> new BossConfig(0.0, 0));
        assertThrows(IllegalArgumentException.class, () -> new BossConfig(1.0, 0));
        assertThrows(IllegalArgumentException.class, () -> new BossConfig(-0.1, 0));
        assertThrows(IllegalArgumentException.class, () -> new BossConfig(1.1, 0));
        assertThrows(IllegalArgumentException.class, () -> new BossConfig(Double.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> new BossConfig(Double.POSITIVE_INFINITY, 0));
        assertThrows(IllegalArgumentException.class, () -> new BossConfig(0.5, -1));
        assertThrows(IllegalArgumentException.class,
                () -> new BossConfig(0.5, BossConfig.MAX_COOLDOWN_TICKS + 1));
    }

    @Test
    void bossSnapshotAndTransitionResultValidateState() {
        BossStateSnapshot snapshot = new BossStateSnapshot(0.5, 10, true, false);
        assertEquals(0.5, snapshot.healthRatio());
        assertEquals(10, snapshot.currentTick());
        assertTrue(snapshot.active());
        assertFalse(snapshot.removed());
        new BossStateSnapshot(0.0, 0, false, true);
        new BossStateSnapshot(1.0, Long.MAX_VALUE, true, false);
        assertThrows(IllegalArgumentException.class, () -> new BossStateSnapshot(-0.01, 0, true, false));
        assertThrows(IllegalArgumentException.class, () -> new BossStateSnapshot(1.01, 0, true, false));
        assertThrows(IllegalArgumentException.class, () -> new BossStateSnapshot(Double.NaN, 0, true, false));
        assertThrows(IllegalArgumentException.class,
                () -> new BossStateSnapshot(Double.POSITIVE_INFINITY, 0, true, false));
        assertThrows(IllegalArgumentException.class, () -> new BossStateSnapshot(0.5, -1, true, false));

        BossTransitionResult transition = new BossTransitionResult(
                true, BossPhase.PHASE_1, BossPhase.PHASE_2, 5, 1, "Transitioned");
        assertTrue(transition.transitioned());
        assertEquals(BossPhase.PHASE_1, transition.previousPhase());
        assertEquals(BossPhase.PHASE_2, transition.currentPhase());
        assertEquals(5, transition.evaluatedTick());
        assertEquals(1, transition.totalTransitions());
        assertEquals("Transitioned", transition.reason());

        BossTransitionResult noTransition = new BossTransitionResult(
                false, BossPhase.PHASE_1, BossPhase.PHASE_1, 5, 0, "Above threshold");
        assertFalse(noTransition.transitioned());
        new BossTransitionResult(
                false, BossPhase.PHASE_2, BossPhase.PHASE_2, 6, 1, "Already second phase");

        assertThrows(IllegalArgumentException.class, () -> new BossTransitionResult(
                true, BossPhase.PHASE_2, BossPhase.PHASE_2, 5, 1, "Bad"));
        assertThrows(IllegalArgumentException.class, () -> new BossTransitionResult(
                true, BossPhase.PHASE_1, BossPhase.PHASE_2, 5, 0, "Bad"));
        assertThrows(IllegalArgumentException.class, () -> new BossTransitionResult(
                false, BossPhase.PHASE_1, BossPhase.PHASE_2, 5, 0, "Bad"));
        assertThrows(IllegalArgumentException.class, () -> new BossTransitionResult(
                false, BossPhase.PHASE_1, BossPhase.PHASE_1, 5, 1, "Bad"));
        assertThrows(IllegalArgumentException.class, () -> new BossTransitionResult(
                false, BossPhase.PHASE_2, BossPhase.PHASE_2, 5, 0, "Bad"));
        assertThrows(IllegalArgumentException.class, () -> new BossTransitionResult(
                false, BossPhase.PHASE_1, BossPhase.PHASE_1, -1, 0, "Bad"));
        assertThrows(IllegalArgumentException.class, () -> new BossTransitionResult(
                false, BossPhase.PHASE_1, BossPhase.PHASE_1, 1, 0, " "));
        assertThrows(IllegalArgumentException.class, () -> new BossTransitionResult(
                false, BossPhase.PHASE_1, BossPhase.PHASE_1, 1, 0,
                "x".repeat(BossTransitionResult.MAX_REASON_LENGTH + 1)));
        assertThrows(NullPointerException.class, () -> new BossTransitionResult(
                false, null, BossPhase.PHASE_1, 1, 0, "Bad"));
        assertThrows(NullPointerException.class, () -> new BossTransitionResult(
                false, BossPhase.PHASE_1, BossPhase.PHASE_1, 1, 0, null));
    }

    @Test
    void dropEntryAndDroppedItemValidateBounds() {
        DropEntry entry = new DropEntry("example:bone", "minecraft:bone", 10.0, 1, 3);
        assertEquals("example:bone", entry.id());
        assertEquals("minecraft:bone", entry.itemId());
        assertEquals(10.0, entry.weight());
        assertEquals(1, entry.minQuantity());
        assertEquals(3, entry.maxQuantity());
        new DropEntry("example:max", "minecraft:diamond", DropEntry.MAX_WEIGHT, 64, 64);

        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("Bad ID", "minecraft:bone", 1.0, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "bone", 1.0, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "example:bone", 1.0, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "minecraft:Bone", 1.0, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "minecraft:bone", 0.0, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "minecraft:bone", -1.0, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "minecraft:bone", Double.NaN, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "minecraft:bone",
                        Double.POSITIVE_INFINITY, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "minecraft:bone",
                        DropEntry.MAX_WEIGHT + 0.1, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "minecraft:bone", 1.0, 0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "minecraft:bone", 1.0, 1, 65));
        assertThrows(IllegalArgumentException.class,
                () -> new DropEntry("example:bone", "minecraft:bone", 1.0, 3, 2));

        DroppedItem item = new DroppedItem("example:bone", "minecraft:bone", 3);
        assertEquals(3, item.quantity());
        assertThrows(IllegalArgumentException.class,
                () -> new DroppedItem("Bad ID", "minecraft:bone", 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DroppedItem("example:bone", "example:bone", 1));
        assertThrows(IllegalArgumentException.class,
                () -> new DroppedItem("example:bone", "minecraft:bone", 0));
        assertThrows(IllegalArgumentException.class,
                () -> new DroppedItem("example:bone", "minecraft:bone", 65));
    }

    @Test
    void dropTableSortsEntriesRejectsLimitsAndCopiesDefensively() {
        List<DropEntry> input = new ArrayList<>();
        input.add(new DropEntry("example:z", "minecraft:bone", 1.0, 1, 1));
        input.add(new DropEntry("example:a", "minecraft:arrow", 2.5, 1, 2));
        input.add(new DropEntry("example:m", "minecraft:rotten_flesh", 3.0, 1, 1));
        DropTable table = new DropTable(input);
        input.clear();

        assertEquals(List.of("example:a", "example:m", "example:z"),
                table.entries().stream().map(DropEntry::id).toList());
        assertEquals(6.5, table.totalWeight(), 1.0e-12);
        assertFalse(table.isEmpty());
        assertTrue(DropTable.EMPTY.isEmpty());
        assertEquals(0.0, DropTable.EMPTY.totalWeight());
        dropTableEntriesAreImmutable(table);

        assertThrows(IllegalArgumentException.class, () -> new DropTable(List.of(
                new DropEntry("example:a", "minecraft:bone", 1.0, 1, 1),
                new DropEntry("example:a", "minecraft:arrow", 1.0, 1, 1))));
        assertThrows(NullPointerException.class, () -> new DropTable(List.of(
                new DropEntry("example:a", "minecraft:bone", 1.0, 1, 1), null)));

        List<DropEntry> sixtyFour = new ArrayList<>();
        for (int index = 0; index < DropTable.MAX_ENTRIES; index++) {
            sixtyFour.add(new DropEntry(
                    "example:d" + index, "minecraft:bone", 1.0, 1, 1));
        }
        assertEquals(64, new DropTable(sixtyFour).entries().size());
        List<DropEntry> sixtyFive = new ArrayList<>(sixtyFour);
        sixtyFive.add(new DropEntry("example:d64", "minecraft:bone", 1.0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new DropTable(sixtyFive));

        List<DropEntry> heavy = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            heavy.add(new DropEntry("example:h" + index, "minecraft:bone",
                    DropEntry.MAX_WEIGHT, 1, 1));
        }
        assertEquals(DropTable.MAX_TOTAL_WEIGHT, new DropTable(heavy).totalWeight());
        heavy.add(new DropEntry("example:h10", "minecraft:bone", DropEntry.MAX_WEIGHT, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new DropTable(heavy));
    }

    private static void dropTableEntriesAreImmutable(DropTable table) {
        assertThrows(UnsupportedOperationException.class, () -> table.entries().clear());
    }

    @Test
    void dropRollResultMobReloadResultAndIdentifiersValidate() {
        List<DroppedItem> items = new ArrayList<>();
        items.add(new DroppedItem("example:a", "minecraft:bone", 1));
        DropRollResult result = new DropRollResult(items);
        items.clear();
        assertEquals(1, result.drops().size());
        assertThrows(UnsupportedOperationException.class, () -> result.drops().clear());
        assertTrue(DropRollResult.empty().drops().isEmpty());
        assertThrows(NullPointerException.class, () -> new DropRollResult(null));

        MobReloadResult success = new MobReloadResult(true, 2, List.of());
        assertTrue(success.success());
        assertEquals(2, success.definitionCount());
        MobReloadResult failure = new MobReloadResult(false, 2, List.of("mob.yml: error"));
        assertFalse(failure.success());
        assertEquals(List.of("mob.yml: error"), failure.errors());
        assertThrows(IllegalArgumentException.class,
                () -> new MobReloadResult(true, 1, List.of("error")));
        assertThrows(IllegalArgumentException.class,
                () -> new MobReloadResult(false, 1, List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new MobReloadResult(true, -1, List.of()));
        assertThrows(NullPointerException.class, () -> new MobReloadResult(true, 1, null));

        assertTrue(MobIdentifiers.isValidNamespacedId("example:bone_guard"));
        assertFalse(MobIdentifiers.isValidNamespacedId("Example:bone_guard"));
        assertFalse(MobIdentifiers.isValidNamespacedId("bone_guard"));
        assertTrue(MobIdentifiers.isValidEntityTypeId("minecraft:wither_skeleton"));
        assertFalse(MobIdentifiers.isValidEntityTypeId("minecraft:Zombie"));
        assertFalse(MobIdentifiers.isValidEntityTypeId("example:zombie"));
        assertTrue(MobIdentifiers.isValidItemId("minecraft:iron_sword"));
        assertFalse(MobIdentifiers.isValidItemId("minecraft:Iron_Sword"));
        assertFalse(MobIdentifiers.isValidItemId("mystery:iron_sword"));
        assertFalse(MobIdentifiers.isValidItemId("minecraft:"));
        assertEquals("example:id", MobIdentifiers.requireNamespacedId("id", "example:id"));
        assertEquals("minecraft:bone", MobIdentifiers.requireItemId("item", "minecraft:bone"));
        assertThrows(NullPointerException.class,
                () -> MobIdentifiers.requireNamespacedId("id", null));
        assertThrows(IllegalArgumentException.class,
                () -> MobIdentifiers.requireItemId("item", "bone"));
    }
}
