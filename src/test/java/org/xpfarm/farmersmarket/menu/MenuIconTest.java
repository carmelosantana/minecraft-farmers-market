/*
 * FarmersMarket - tests for the pure menu-icon builder.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.farmersmarket.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.xpfarm.farmersmarket.ledger.Diamonds;
import org.xpfarm.farmersmarket.market.ItemClass;
import org.xpfarm.farmersmarket.market.ListingRow;
import org.xpfarm.farmersmarket.market.ListingStatus;

class MenuIconTest {

    private static ListingRow listing(long id, String materialKey, String displayName,
            String summary, int amount, long priceDust, byte[] itemBytes) {
        return new ListingRow(id, UUID.randomUUID(), ItemClass.UNIQUE, "u:key", materialKey,
                displayName, summary, amount, priceDust, itemBytes, 1L, 2L,
                ListingStatus.ACTIVE, null, null);
    }

    @Test
    void forListingMapsTheLightweightFields() {
        MenuIcon icon = MenuIcon.forListing(
                listing(7, "minecraft:iron_ingot", "Iron Ingot", "iron ingot", 64, 3_000L,
                        new byte[] {1, 2, 3}));

        assertEquals("minecraft:iron_ingot", icon.material());
        assertEquals("Iron Ingot", icon.name());
        assertInstanceOf(MenuAction.Buy.class, icon.action());
        assertEquals(7L, ((MenuAction.Buy) icon.action()).listingId());
        assertTrue(icon.lore().stream().anyMatch(l -> l.contains("64")), "lore names the amount");
        assertTrue(icon.lore().stream().anyMatch(l -> l.contains(Diamonds.ofDust(3_000L).format())),
                "lore names the formatted price");
    }

    @Test
    void forListingFallsBackToSummaryWhenDisplayNameIsBlank() {
        MenuIcon icon = MenuIcon.forListing(
                listing(1, "minecraft:stone", "  ", "a lump of stone", 1, 1_000L, new byte[0]));
        assertEquals("a lump of stone", icon.name());
    }

    @Test
    void forListingNeverReadsItemBytes() {
        // Two listings identical but for their serialized bytes must produce an identical icon:
        // that is the Geyser #3001 mitigation stated as a test. If the builder ever decoded the
        // bytes into the icon, these would differ.
        ListingRow light = listing(9, "minecraft:diamond", "Diamond", "diamond", 5, 5_000L,
                new byte[] {0});
        ListingRow heavy = listing(9, "minecraft:diamond", "Diamond", "diamond", 5, 5_000L,
                new byte[4096]); // a large NBT-ish blob

        assertEquals(MenuIcon.forListing(light), MenuIcon.forListing(heavy));
    }
}
