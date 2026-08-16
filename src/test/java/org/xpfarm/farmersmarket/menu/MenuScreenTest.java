/*
 * FarmersMarket - tests for the pure menu screen layout.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.farmersmarket.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.xpfarm.farmersmarket.market.ItemClass;
import org.xpfarm.farmersmarket.market.ListingRow;
import org.xpfarm.farmersmarket.market.ListingStatus;

class MenuScreenTest {

    private static ListingRow listing(long id) {
        return new ListingRow(id, UUID.randomUUID(), ItemClass.UNIQUE, "u:key",
                "minecraft:iron_ingot", "Iron Ingot", "iron ingot", 1, 1_000L, new byte[] {1},
                1L, 2L, ListingStatus.ACTIVE, null, null);
    }

    private static List<ListingRow> listings(int n) {
        List<ListingRow> rows = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            rows.add(listing(i + 1));
        }
        return rows;
    }

    @Test
    void browsePutsListingsInTheTopSlotsAndControlsOnTheBottomRow() {
        Map<Integer, MenuIcon> icons = MenuScreen.browse(listings(3), 1, false, false,
                "10 diamonds", "500 diamonds", 0);

        assertInstanceOf(MenuAction.Buy.class, icons.get(0).action());
        assertInstanceOf(MenuAction.Buy.class, icons.get(2).action());
        assertEquals(MenuAction.Nav.NOOP, icons.get(MenuScreen.BALANCE_SLOT).action());
        assertEquals(MenuAction.Nav.NOOP, icons.get(MenuScreen.POT_SLOT).action());
        assertEquals(MenuAction.Nav.DEPOSIT_ALL, icons.get(MenuScreen.DEPOSIT_SLOT).action());
        assertEquals(MenuAction.Nav.CLOSE, icons.get(MenuScreen.CLOSE_SLOT).action());
        assertTrue(icons.get(MenuScreen.BALANCE_SLOT).lore().contains("10 diamonds"));
        assertTrue(icons.get(MenuScreen.POT_SLOT).lore().contains("500 diamonds"));
    }

    @Test
    void claimSlotIsInertWhenNothingIsPendingAndActiveOtherwise() {
        Map<Integer, MenuIcon> none = MenuScreen.browse(listings(0), 1, false, false, "0", "0", 0);
        assertEquals(MenuAction.Nav.NOOP, none.get(MenuScreen.CLAIM_SLOT).action());

        Map<Integer, MenuIcon> some = MenuScreen.browse(listings(0), 1, false, false, "0", "0", 4);
        assertEquals(MenuAction.Nav.CLAIM_ALL, some.get(MenuScreen.CLAIM_SLOT).action());
        assertTrue(some.get(MenuScreen.CLAIM_SLOT).lore().stream().anyMatch(l -> l.contains("4")));
    }

    @Test
    void prevAndNextAppearOnlyWhenTheyExist() {
        Map<Integer, MenuIcon> only = MenuScreen.browse(listings(1), 1, false, false, "0", "0", 0);
        assertFalse(only.containsKey(MenuScreen.PREV_SLOT));
        assertFalse(only.containsKey(MenuScreen.NEXT_SLOT));

        Map<Integer, MenuIcon> middle = MenuScreen.browse(listings(1), 2, true, true, "0", "0", 0);
        assertEquals(MenuAction.Nav.PAGE_PREV, middle.get(MenuScreen.PREV_SLOT).action());
        assertEquals(MenuAction.Nav.PAGE_NEXT, middle.get(MenuScreen.NEXT_SLOT).action());
    }

    @Test
    void browseNeverPlacesMoreThanAPageOfListings() {
        Map<Integer, MenuIcon> icons = MenuScreen.browse(listings(60), 1, false, true,
                "0", "0", 0);
        for (int slot = 0; slot < MenuScreen.PAGE_SIZE; slot++) {
            assertInstanceOf(MenuAction.Buy.class, icons.get(slot).action(),
                    "slot " + slot + " should hold a listing");
        }
        // Slot 45 is the balance control, never a 46th listing.
        assertEquals(MenuAction.Nav.NOOP, icons.get(MenuScreen.BALANCE_SLOT).action());
    }

    @Test
    void confirmScreenHasConfirmItemAndCancel() {
        Map<Integer, MenuIcon> icons = MenuScreen.confirm(listing(42));

        assertInstanceOf(MenuAction.Confirm.class, icons.get(0).action());
        assertEquals(42L, ((MenuAction.Confirm) icons.get(0).action()).listingId());
        assertEquals(MenuAction.Nav.NOOP, icons.get(4).action());
        assertEquals(MenuAction.Nav.CANCEL, icons.get(8).action());
    }
}
