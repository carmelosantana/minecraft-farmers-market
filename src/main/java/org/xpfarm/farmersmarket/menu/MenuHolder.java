/*
 * FarmersMarket - the InventoryHolder that identifies a market menu and carries its click context.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.farmersmarket.menu;

import java.util.Map;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

/**
 * Marks an inventory as one of ours and carries everything a click needs: which screen it is, the
 * browse page (or the confirm target), and the {@code slot -> action} map. The listener recognises
 * a menu by {@code inventory.getHolder() instanceof MenuHolder}, never by matching the title.
 */
public final class MenuHolder implements InventoryHolder {

    /** Which screen this holder backs. */
    public enum Kind { BROWSE, CONFIRM }

    private final Kind kind;
    private final int page;
    private final long targetListingId;
    private final Map<Integer, MenuAction> actions;
    private Inventory inventory;

    public MenuHolder(Kind kind, int page, long targetListingId, Map<Integer, MenuAction> actions) {
        this.kind = kind;
        this.page = page;
        this.targetListingId = targetListingId;
        this.actions = Map.copyOf(actions);
    }

    public Kind kind() {
        return kind;
    }

    /** The browse page this holder shows; a confirm screen carries the originating browse page. */
    public int page() {
        return page;
    }

    /** The listing a confirm screen buys; {@code 0} for a browse screen. */
    public long targetListingId() {
        return targetListingId;
    }

    /** The action at {@code slot}, or {@code null} for an empty/undecorated slot. */
    public MenuAction actionAt(int slot) {
        return actions.get(slot);
    }

    void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
