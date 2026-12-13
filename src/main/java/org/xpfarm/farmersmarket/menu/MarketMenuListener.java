/*
 * FarmersMarket - turns clicks and drags on a market menu into controller calls, cancelling moves.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.farmersmarket.menu;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * The only place Bukkit inventory events reach the menu. A click or drag in one of our menus is
 * always cancelled -- no item ever moves in or out -- and a click on a decorated top-inventory slot
 * is forwarded to the controller. Menus are recognised by their {@link MenuHolder}, never by title.
 */
public final class MarketMenuListener implements Listener {

    private final MarketMenuController controller;

    public MarketMenuListener(MarketMenuController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuHolder holder)) {
            return;
        }
        // Cancel unconditionally: this also blocks shift-clicks and hotbar swaps from the player's
        // own inventory that would otherwise push an item into the menu.
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        int raw = event.getRawSlot();
        if (raw < 0 || raw >= event.getInventory().getSize()) {
            return; // a click in the player's own inventory: cancelled above, no action to run
        }
        controller.handleClick(player, holder, raw);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof MenuHolder) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        controller.forget(event.getPlayer().getUniqueId());
    }
}
