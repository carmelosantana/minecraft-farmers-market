/*
 * FarmersMarket - builds and opens a sanitized chest inventory from a slot -> icon map.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.farmersmarket.menu;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Turns a {@code slot -> MenuIcon} map into a Bukkit inventory and opens it. Every item is a fresh
 * {@code ItemStack(material)} carrying only a plain display name and lore -- no listing NBT is ever
 * read here, so a heavy-NBT listing cannot produce a heavy icon for Geyser to translate.
 */
public final class MarketMenuView {

    private final Logger log;

    public MarketMenuView(Logger log) {
        this.log = log;
    }

    /**
     * Builds a {@link MenuHolder}-backed inventory of {@code rows} rows from {@code icons} and opens
     * it for {@code player}. Must be called on the main thread.
     */
    public void open(Player player, String title, int rows, MenuHolder.Kind kind, int page,
            long targetListingId, Map<Integer, MenuIcon> icons) {
        Map<Integer, MenuAction> actions = new HashMap<>();
        icons.forEach((slot, icon) -> actions.put(slot, icon.action()));

        MenuHolder holder = new MenuHolder(kind, page, targetListingId, actions);
        Inventory inventory = Bukkit.createInventory(holder, rows * 9, Component.text(title));
        holder.setInventory(inventory);
        icons.forEach((slot, icon) -> inventory.setItem(slot, toItem(icon)));
        player.openInventory(inventory);
    }

    private ItemStack toItem(MenuIcon icon) {
        Material material = Material.matchMaterial(icon.material());
        if (material == null || material.isAir()) {
            log.log(Level.FINE, "FarmersMarket: menu icon material '" + icon.material()
                    + "' did not resolve; using PAPER.");
            material = Material.PAPER;
        }
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(plain(icon.name(), NamedTextColor.WHITE));
            if (!icon.lore().isEmpty()) {
                List<Component> lore = icon.lore().stream()
                        .map(line -> plain(line, NamedTextColor.GRAY))
                        .toList();
                meta.lore(lore);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** A plain, non-italic component -- item meta defaults to italic, which reads as "renamed". */
    private static Component plain(String text, NamedTextColor colour) {
        return Component.text(text, colour).decoration(TextDecoration.ITALIC, false);
    }
}
