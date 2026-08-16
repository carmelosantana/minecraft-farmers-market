/*
 * FarmersMarket - what a menu slot shows, built without ever decoding a listing's item bytes.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.farmersmarket.menu;

import java.util.List;
import java.util.Objects;
import org.xpfarm.farmersmarket.ledger.Diamonds;
import org.xpfarm.farmersmarket.market.ListingRow;

/**
 * One slot's icon: a Bukkit {@code Material} name, a display name, lore lines, and the action a
 * click runs. All plain text -- the Bukkit view turns {@code material} into a real material and
 * builds a sanitized {@code ItemStack} from these fields alone.
 *
 * <p><b>Never built from a listing's {@code itemBytes}.</b> A browse icon is derived only from the
 * lightweight display fields a {@link ListingRow} already carries, so a listing with heavy item NBT
 * cannot produce a heavy icon that trips Geyser's inventory translation to Bedrock.
 */
public record MenuIcon(String material, String name, List<String> lore, MenuAction action) {

    public MenuIcon {
        Objects.requireNonNull(material, "material");
        Objects.requireNonNull(name, "name");
        lore = lore == null ? List.of() : List.copyOf(lore);
        Objects.requireNonNull(action, "action");
    }

    /** The buy icon for one active listing: click opens its confirm screen. */
    public static MenuIcon forListing(ListingRow row) {
        Objects.requireNonNull(row, "row");
        List<String> lore = List.of(
                "Amount: " + row.amount(),
                "Price: " + Diamonds.ofDust(row.priceDust()).format() + " diamonds",
                "Listing #" + row.id() + " -- click to buy");
        return new MenuIcon(row.materialKey(), nameOf(row), lore, new MenuAction.Buy(row.id()));
    }

    /** The name to show for a listing: its display name, or its summary when the name is blank. */
    public static String nameOf(ListingRow row) {
        Objects.requireNonNull(row, "row");
        return row.displayName() != null && !row.displayName().isBlank()
                ? row.displayName()
                : row.summary();
    }
}
