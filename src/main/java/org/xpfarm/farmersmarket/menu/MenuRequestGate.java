/*
 * FarmersMarket - limits each player to one in-flight menu read, coalescing the rest.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.farmersmarket.menu;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * One in-flight menu read per player. Opening the browse screen costs five database reads, and a
 * player spamming clicks (or a macro) would otherwise queue five more per click. While a read is in
 * flight, further requests from the same player are not submitted; the latest one is remembered
 * and replayed once when the in-flight read settles, so the screen still ends up current (for
 * example after a deposit) without ever queuing more than one read per player.
 *
 * <p>Thread-safe: requests arrive on the main thread, completions may arrive on the database
 * thread.
 *
 * @param <R> what a request carries (the page to open)
 */
final class MenuRequestGate<R> {

    private final Map<UUID, Slot<R>> slots = new HashMap<>();

    /**
     * Asks to start a request for {@code player}.
     *
     * @return {@code true} if the caller should submit it now; {@code false} if one is already in
     *         flight, in which case {@code request} replaces any earlier deferred one
     */
    synchronized boolean tryStart(UUID player, R request) {
        Objects.requireNonNull(player, "player");
        Slot<R> slot = slots.get(player);
        if (slot == null) {
            slots.put(player, new Slot<>());
            return true;
        }
        slot.deferred = request;
        return false;
    }

    /**
     * Marks {@code player}'s in-flight request as settled.
     *
     * @return the latest request deferred meanwhile, which the caller should start (the player
     *         stays marked in flight for it); or {@code null} if none, and the player is free
     */
    synchronized R finish(UUID player) {
        Slot<R> slot = slots.get(player);
        if (slot == null) {
            return null;
        }
        R next = slot.deferred;
        if (next == null) {
            slots.remove(player);
        } else {
            slot.deferred = null;
        }
        return next;
    }

    /** Forgets {@code player} entirely (quit), dropping any deferred request. */
    synchronized void forget(UUID player) {
        slots.remove(player);
    }

    private static final class Slot<R> {
        private R deferred;
    }
}
