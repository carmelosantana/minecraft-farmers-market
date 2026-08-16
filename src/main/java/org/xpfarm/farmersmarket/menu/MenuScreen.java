/*
 * FarmersMarket - the pure slot layout of the market menu's browse and confirm screens.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.farmersmarket.menu;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.xpfarm.farmersmarket.ledger.Diamonds;
import org.xpfarm.farmersmarket.market.ListingRow;

/**
 * The market menu's screens as pure {@code slot -> icon} maps. No Bukkit types: the view renders
 * the map into an inventory and reads clicks back against it. A double chest is 54 slots; the top
 * 45 (0..44) hold listings, the bottom row (45..53) holds the dashboard and paging controls.
 */
public final class MenuScreen {

    private MenuScreen() {
    }

    /** Listings shown per browse page: the top 45 slots. */
    public static final int PAGE_SIZE = 45;

    public static final int BALANCE_SLOT = 45;
    public static final int POT_SLOT = 46;
    public static final int DEPOSIT_SLOT = 47;
    public static final int CLAIM_SLOT = 48;
    public static final int CLOSE_SLOT = 49;
    // 50 and 51 are spacers.
    public static final int PREV_SLOT = 52;
    public static final int NEXT_SLOT = 53;

    public static final String TITLE = "Market";
    public static final String CONFIRM_TITLE = "Confirm purchase";

    // Control-icon materials, as plain Bukkit Material names the view resolves with matchMaterial.
    static final String BALANCE_MATERIAL = "SUNFLOWER";
    static final String POT_MATERIAL = "EMERALD";
    static final String DEPOSIT_MATERIAL = "CHEST";
    static final String CLAIM_MATERIAL = "HOPPER";
    static final String CLOSE_MATERIAL = "BARRIER";
    static final String ARROW_MATERIAL = "ARROW";
    static final String SPACER_MATERIAL = "GRAY_STAINED_GLASS_PANE";
    static final String CONFIRM_MATERIAL = "LIME_WOOL";
    static final String CANCEL_MATERIAL = "RED_WOOL";

    /**
     * The browse screen. {@code pageRows} are the listings for the already-fetched page (at most
     * {@link #PAGE_SIZE} are placed; any surplus is ignored). {@code hasPrev}/{@code hasNext} are
     * decided by the caller from whether earlier/later pages exist.
     */
    public static Map<Integer, MenuIcon> browse(List<ListingRow> pageRows, int page,
            boolean hasPrev, boolean hasNext, String balanceLine, String potLine,
            int pendingCount) {
        Objects.requireNonNull(pageRows, "pageRows");
        Objects.requireNonNull(balanceLine, "balanceLine");
        Objects.requireNonNull(potLine, "potLine");
        Map<Integer, MenuIcon> icons = new LinkedHashMap<>();

        for (int i = 0; i < pageRows.size() && i < PAGE_SIZE; i++) {
            icons.put(i, MenuIcon.forListing(pageRows.get(i)));
        }

        icons.put(BALANCE_SLOT, new MenuIcon(BALANCE_MATERIAL, "Your balance",
                List.of(balanceLine), MenuAction.Nav.NOOP));
        icons.put(POT_SLOT, new MenuIcon(POT_MATERIAL, "Community pot",
                List.of(potLine), MenuAction.Nav.NOOP));
        icons.put(DEPOSIT_SLOT, new MenuIcon(DEPOSIT_MATERIAL, "Deposit all diamonds",
                List.of("Move every diamond you hold", "into the market"),
                MenuAction.Nav.DEPOSIT_ALL));
        icons.put(CLAIM_SLOT, claimIcon(pendingCount));
        icons.put(CLOSE_SLOT, new MenuIcon(CLOSE_MATERIAL, "Close", List.of(),
                MenuAction.Nav.CLOSE));
        // Slots 50 and 51 are filled spacers between the dashboard and the paging arrows.
        icons.put(50, new MenuIcon(SPACER_MATERIAL, " ", List.of(), MenuAction.Nav.NOOP));
        icons.put(51, new MenuIcon(SPACER_MATERIAL, " ", List.of(), MenuAction.Nav.NOOP));

        if (hasPrev) {
            icons.put(PREV_SLOT, new MenuIcon(ARROW_MATERIAL, "Previous page",
                    List.of("Page " + (page - 1)), MenuAction.Nav.PAGE_PREV));
        }
        if (hasNext) {
            icons.put(NEXT_SLOT, new MenuIcon(ARROW_MATERIAL, "Next page",
                    List.of("Page " + (page + 1)), MenuAction.Nav.PAGE_NEXT));
        }
        return icons;
    }

    private static MenuIcon claimIcon(int pendingCount) {
        if (pendingCount <= 0) {
            return new MenuIcon(SPACER_MATERIAL, "Nothing to claim", List.of(),
                    MenuAction.Nav.NOOP);
        }
        return new MenuIcon(CLAIM_MATERIAL, "Claim items",
                List.of(pendingCount + (pendingCount == 1 ? " item waiting" : " items waiting")),
                MenuAction.Nav.CLAIM_ALL);
    }

    /**
     * The confirm screen for buying one listing: a single 9-slot row. Confirm at slot 0, the item
     * (display only) at slot 4, cancel at slot 8. Built only from the listing's lightweight fields.
     */
    public static Map<Integer, MenuIcon> confirm(ListingRow row) {
        Objects.requireNonNull(row, "row");
        String price = Diamonds.ofDust(row.priceDust()).format();
        Map<Integer, MenuIcon> icons = new LinkedHashMap<>();
        icons.put(0, new MenuIcon(CONFIRM_MATERIAL, "Confirm",
                List.of("Buy for " + price + " diamonds"),
                new MenuAction.Confirm(row.id())));
        icons.put(4, new MenuIcon(row.materialKey(), MenuIcon.nameOf(row),
                List.of("Amount: " + row.amount(), "Price: " + price + " diamonds"),
                MenuAction.Nav.NOOP));
        icons.put(8, new MenuIcon(CANCEL_MATERIAL, "Cancel", List.of(), MenuAction.Nav.CANCEL));
        return icons;
    }
}
