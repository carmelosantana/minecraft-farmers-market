/*
 * FarmersMarket - opens the market menu, routes its clicks, and delegates every money/item action.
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
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.xpfarm.farmersmarket.command.MarketCommand;
import org.xpfarm.farmersmarket.command.MarketResolver;
import org.xpfarm.farmersmarket.ledger.Diamonds;
import org.xpfarm.farmersmarket.ledger.Ledger;
import org.xpfarm.farmersmarket.market.ListingRow;
import org.xpfarm.farmersmarket.market.ListingStatus;
import org.xpfarm.farmersmarket.market.MarketService;
import org.xpfarm.farmersmarket.market.PendingItemRow;

/**
 * Opens and drives the market chest-GUI. It performs only reads itself (browse, pot, balance,
 * pending); every money or item action -- buy, deposit-all, claim-all -- is delegated to the
 * matching {@link MarketCommand} handler, so the menu adds no economy logic.
 *
 * <p>Async reads settle off the main thread; this class hops back to the main thread before it
 * touches an inventory, and re-resolves the player each hop so a logoff mid-fetch is harmless.
 * Each player has at most one menu read in flight ({@link MenuRequestGate}), and
 * {@code farmersmarket.use} is rechecked when a read lands and before every click action.
 */
public final class MarketMenuController {

    private final Plugin plugin;
    private final Logger log;
    private final Ledger ledger;
    private final MarketService market;
    private final MarketCommand commands;
    private final MarketMenuView view;
    private final MenuRequestGate<MenuRequest> gate = new MenuRequestGate<>();

    /** One menu read a player asked for. */
    private sealed interface MenuRequest {
        record Browse(int page) implements MenuRequest {
        }

        record Confirm(long listingId, int originPage) implements MenuRequest {
        }
    }

    public MarketMenuController(Plugin plugin, Ledger ledger, MarketService market,
            MarketCommand commands) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.log = plugin.getLogger();
        this.ledger = Objects.requireNonNull(ledger, "ledger");
        this.market = Objects.requireNonNull(market, "market");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.view = new MarketMenuView(log);
    }

    /** Opens the menu at its first page. Wired to the {@code MENU} outcome via setMenuOpener. */
    public void open(Player player) {
        openBrowse(player, 1);
    }

    /** Drops {@code player}'s request state; called on quit. */
    void forget(UUID player) {
        gate.forget(player);
    }

    private void openBrowse(Player player, int page) {
        start(player.getUniqueId(), new MenuRequest.Browse(page));
    }

    private void openConfirm(Player player, long listingId, int originPage) {
        start(player.getUniqueId(), new MenuRequest.Confirm(listingId, originPage));
    }

    /** Submits {@code request} now, or defers it if this player already has a read in flight. */
    private void start(UUID id, MenuRequest request) {
        if (gate.tryStart(id, request)) {
            submit(id, request);
        }
    }

    private void submit(UUID id, MenuRequest request) {
        switch (request) {
            case MenuRequest.Browse browse -> fetchBrowse(id, browse.page());
            case MenuRequest.Confirm confirm -> fetchConfirm(id, confirm.listingId(), confirm.originPage());
        }
    }

    /**
     * Settles {@code id}'s in-flight read. Returns {@code true} if a newer request was deferred
     * meanwhile and has been started in its place -- the caller then skips rendering its now-stale
     * result.
     */
    private boolean settle(UUID id) {
        MenuRequest next = gate.finish(id);
        if (next == null) {
            return false;
        }
        if (!plugin.isEnabled()) {
            gate.forget(id);
            return true;
        }
        submit(id, next);
        return true;
    }

    /**
     * Whether {@code player} may still use the market. Rechecked when an async read lands and
     * before every action, because permissions can be revoked while a menu is open; on failure
     * the menu is closed.
     */
    private boolean stillAllowed(Player player) {
        if (player.hasPermission(MarketResolver.USE_PERMISSION)) {
            return true;
        }
        player.closeInventory();
        player.sendMessage(text("You no longer have permission to use the market.", NamedTextColor.RED));
        return false;
    }

    private void fetchBrowse(UUID id, int page) {
        // Page the listings at exactly PAGE_SIZE (so the DB offset advances contiguously), and
        // learn whether a next page exists with a cheap 1-row probe of the next page's first row.
        // browse computes offset = (page - 1) * pageSize, so a 1-row page at (page * PAGE_SIZE + 1)
        // resolves to offset page * PAGE_SIZE -- exactly the first listing beyond this page.
        CompletableFuture<List<ListingRow>> pageF = market.browse(null, page, MenuScreen.PAGE_SIZE);
        CompletableFuture<List<ListingRow>> nextProbeF =
                market.browse(null, page * MenuScreen.PAGE_SIZE + 1, 1);
        CompletableFuture<Diamonds> potF = market.communityPotBalance();
        CompletableFuture<Diamonds> balanceF = ledger.balance(id);
        CompletableFuture<List<PendingItemRow>> pendingF = market.pendingFor(id);

        CompletableFuture.allOf(pageF, nextProbeF, potF, balanceF, pendingF)
                .whenComplete((ignored, failure) -> {
                    if (settle(id)) {
                        return;
                    }
                    onMain(id, () -> {
                        Player online = plugin.getServer().getPlayer(id);
                        if (online == null || !stillAllowed(online)) {
                            return;
                        }
                        if (failure != null) {
                            online.sendMessage(text("Could not open the market just now. "
                                    + "Try again in a moment.", NamedTextColor.RED));
                            log.log(Level.WARNING, "FarmersMarket: could not read the market to open "
                                    + "the menu for " + id + ".", failure);
                            return;
                        }
                        List<ListingRow> pageRows = pageF.join();
                        if (pageRows.isEmpty() && page > 1) {
                            // The tail shrank under us; fall back to the first page rather than an
                            // empty screen. openBrowse re-fetches, so this is one extra read, not a loop.
                            openBrowse(online, 1);
                            return;
                        }
                        boolean hasPrev = page > 1;
                        boolean hasNext = !nextProbeF.join().isEmpty();
                        String balanceLine = balanceF.join().format() + " diamonds";
                        String potLine = potF.join().format() + " diamonds";
                        int pendingCount = pendingF.join().size();
                        view.open(online, MenuScreen.TITLE, 6, MenuHolder.Kind.BROWSE, page, 0L,
                                MenuScreen.browse(pageRows, page, hasPrev, hasNext, balanceLine,
                                        potLine, pendingCount));
                    });
                });
    }

    private void fetchConfirm(UUID id, long listingId, int originPage) {
        market.findListing(listingId).whenComplete((found, failure) -> {
            if (settle(id)) {
                return;
            }
            onMain(id, () -> {
                Player online = plugin.getServer().getPlayer(id);
                if (online == null || !stillAllowed(online)) {
                    return;
                }
                if (failure != null || found.isEmpty() || found.get().status() != ListingStatus.ACTIVE) {
                    online.sendMessage(text("That listing is no longer available.", NamedTextColor.RED));
                    openBrowse(online, 1);
                    return;
                }
                view.open(online, MenuScreen.CONFIRM_TITLE, 1, MenuHolder.Kind.CONFIRM, originPage,
                        listingId, MenuScreen.confirm(found.get()));
            });
        });
    }

    /** Routes one click. Runs on the main thread (the listener is a main-thread event). */
    void handleClick(Player player, MenuHolder holder, int slot) {
        MenuAction action = holder.actionAt(slot);
        if (action == null) {
            return;
        }
        if (!stillAllowed(player)) {
            return;
        }
        if (action instanceof MenuAction.Buy buy) {
            openConfirm(player, buy.listingId(), holder.page());
            return;
        }
        if (action instanceof MenuAction.Confirm confirm) {
            // The command's buy is atomic and reports LISTING_UNAVAILABLE itself if the listing
            // vanished since the confirm screen opened; no pre-check needed here.
            commands.openBuy(player, confirm.listingId());
            openBrowse(player, Math.max(1, holder.page()));
            return;
        }
        MenuAction.Nav nav = (MenuAction.Nav) action;
        switch (nav) {
            case DEPOSIT_ALL -> {
                commands.depositAll(player);
                // The deposit is submitted before the reopen's balance read on the single writer
                // thread, so the reopened screen shows the post-deposit balance.
                openBrowse(player, holder.page());
            }
            case CLAIM_ALL -> {
                commands.claimAll(player);
                openBrowse(player, holder.page());
            }
            case PAGE_PREV -> openBrowse(player, Math.max(1, holder.page() - 1));
            case PAGE_NEXT -> openBrowse(player, holder.page() + 1);
            case CANCEL -> openBrowse(player, Math.max(1, holder.page()));
            case CLOSE -> player.closeInventory();
            case NOOP -> {
                // Display-only slot.
            }
        }
    }

    private void onMain(UUID id, Runnable task) {
        if (!plugin.isEnabled()) {
            return; // shutting down; a menu render owes nobody anything (all reads, no money moved)
        }
        try {
            plugin.getServer().getScheduler().runTask(plugin, task);
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "FarmersMarket: could not schedule a menu update onto the main "
                    + "thread for " + id + ".", e);
        }
    }

    private static Component text(String message, NamedTextColor colour) {
        return Component.text(message, colour);
    }
}
