package io.github.zuyanh445.nexus.api.mobs;

/**
 * One item stack produced by a drop-table roll.
 *
 * @param entryId stable namespaced drop-entry ID that was selected
 * @param itemId validated vanilla item identifier
 * @param quantity rolled quantity in {@code [1, 64]}
 */
public record DroppedItem(String entryId, String itemId, int quantity) {

    public DroppedItem {
        MobIdentifiers.requireNamespacedId("entryId", entryId);
        MobIdentifiers.requireItemId("itemId", itemId);
        if (quantity < DropEntry.MIN_QUANTITY || quantity > DropEntry.MAX_QUANTITY) {
            throw new IllegalArgumentException(
                    "quantity must be between " + DropEntry.MIN_QUANTITY + " and "
                            + DropEntry.MAX_QUANTITY);
        }
    }
}
