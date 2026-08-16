# Market Menu (M3, v0.4.0) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A tap-only chest-GUI front-end over the market — openable with `/market`, Java and Bedrock (Geyser) — to see balance/pot, browse live listings, and buy with a confirm step, built as pure UI over existing `MarketService`/`Ledger`/`MarketCommand` calls.

**Architecture:** A new `org.xpfarm.farmersmarket.menu` package split into a **pure, Bukkit-free core** (`MenuAction`, `MenuIcon`, `MenuScreen` — unit-tested) and a **thin Bukkit shell** (`MenuHolder`, `MarketMenuView`, `MarketMenuController`, `MarketMenuListener` — verified by compilation + gate 7a). Bedrock support is entirely Geyser's automatic Java-inventory translation; no Floodgate, no Cumulus, no dependency on `xpfarm-pizza`. All money/item actions (buy, deposit-all, claim-all) delegate to existing `MarketCommand` handlers — the menu adds no economy logic.

**Tech Stack:** Java 25, Paper API 26.1.2 (`paper-api`), Adventure `Component`/`NamedTextColor`, JUnit Jupiter 5.10. SQLite via the ledger/market (unchanged). Money is integer-only via `Diamonds`.

## Global Constraints

- **No new economy logic.** Buy, deposit-all, and claim-all delegate to existing `MarketCommand` public methods; browse/pot/balance/pending are existing `MarketService`/`Ledger` reads. The menu never calls `Ledger.transfer`, never touches `TransactionRunner`, never moves money itself.
- **Never decode listing `itemBytes` to build an icon.** Menu icons are built only from a `ListingRow`'s lightweight fields (`materialKey`, `displayName`, `summary`, `amount`, `priceDust`, `id`). This is the Geyser heavy-NBT (#3001) mitigation and is enforced by a unit test.
- **Bedrock-safe presentation.** Plain text only in item names/lore: no hover events, no click events, no hex/gradient colours, no strikethrough/underline, no block-ramp glyphs — matching `MarketCommand`'s documented Bedrock-safety rule. Colour via the sixteen legacy `NamedTextColor` names only.
- **Main-thread discipline.** Every `MarketService`/`Ledger` future completes off the main thread; every Bukkit inventory create/open/modify happens on the main thread via `plugin.getServer().getScheduler().runTask(plugin, …)`. Every main-thread hop re-resolves the player by UUID and bails if they are offline.
- **All clicks in a menu inventory are cancelled** (no item ever moves); menu context lives in the `MenuHolder`, not in mutable session state.
- **Version:** this milestone ships as `0.4.0` (`pom.xml` `<version>`).

### Running the build (Maven is not on `PATH`)

Every "run the tests" / "build" step uses this exact prefix:

```bash
[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ] && source "$HOME/.sdkman/bin/sdkman-init.sh"; export PATH="$HOME/.sdkman/candidates/maven/current/bin:$PATH"; mvn --batch-mode --no-transfer-progress <goals>
```

Run a single test class with `-Dtest=ClassName test`; run the whole suite with `verify`.

---

### Task 1: MenuAction + MenuIcon (pure)

The two value types every screen is built from: what a slot *does* (`MenuAction`) and what a slot *shows* (`MenuIcon`), plus the builder that turns a `ListingRow` into a buy icon without ever touching its `itemBytes`.

**Files:**
- Create: `src/main/java/org/xpfarm/farmersmarket/menu/MenuAction.java`
- Create: `src/main/java/org/xpfarm/farmersmarket/menu/MenuIcon.java`
- Test: `src/test/java/org/xpfarm/farmersmarket/menu/MenuIconTest.java`

**Interfaces:**
- Consumes: `org.xpfarm.farmersmarket.market.ListingRow` (fields `id()`, `materialKey()`, `displayName()`, `summary()`, `amount()`, `priceDust()`, `itemBytes()`); `org.xpfarm.farmersmarket.ledger.Diamonds` (`ofDust(long)`, `format()`).
- Produces:
  - `sealed interface MenuAction permits MenuAction.Buy, MenuAction.Confirm, MenuAction.Nav` with `record Buy(long listingId)`, `record Confirm(long listingId)`, and `enum Nav { DEPOSIT_ALL, CLAIM_ALL, PAGE_PREV, PAGE_NEXT, CANCEL, CLOSE, NOOP }`.
  - `record MenuIcon(String material, String name, List<String> lore, MenuAction action)` with `static MenuIcon forListing(ListingRow row)` and `static String nameOf(ListingRow row)`.

- [ ] **Step 1: Write the failing test**

Create `src/test/java/org/xpfarm/farmersmarket/menu/MenuIconTest.java`:

```java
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
        assertTrue(icon.lore().stream().anyMatch(l -> l.contains("3")), "lore names the price");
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
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ] && source "$HOME/.sdkman/bin/sdkman-init.sh"; export PATH="$HOME/.sdkman/candidates/maven/current/bin:$PATH"; mvn --batch-mode --no-transfer-progress -Dtest=MenuIconTest test`
Expected: FAIL — `MenuIcon`/`MenuAction` do not exist (compilation error).

- [ ] **Step 3: Create `MenuAction`**

`src/main/java/org/xpfarm/farmersmarket/menu/MenuAction.java`:

```java
/*
 * FarmersMarket - what a menu slot does when clicked.
 * Copyright (C) 2026 Carmelo Santana
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Affero General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 * See the LICENSE file at the project root for the full license text.
 */
package org.xpfarm.farmersmarket.menu;

/**
 * What clicking a menu slot does. Pure data: the controller switches on it. Every slot has exactly
 * one action; a display-only slot (balance, pot, spacer) carries {@link Nav#NOOP}.
 */
public sealed interface MenuAction permits MenuAction.Buy, MenuAction.Confirm, MenuAction.Nav {

    /** A listing icon on the browse screen: open the confirm screen for this listing. */
    record Buy(long listingId) implements MenuAction {}

    /** The green button on the confirm screen: actually purchase this listing. */
    record Confirm(long listingId) implements MenuAction {}

    /** Every action that needs no id. */
    enum Nav implements MenuAction {
        DEPOSIT_ALL,
        CLAIM_ALL,
        PAGE_PREV,
        PAGE_NEXT,
        CANCEL,
        CLOSE,
        NOOP
    }
}
```

- [ ] **Step 4: Create `MenuIcon`**

`src/main/java/org/xpfarm/farmersmarket/menu/MenuIcon.java`:

```java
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
```

- [ ] **Step 5: Run the test to verify it passes**

Run: `[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ] && source "$HOME/.sdkman/bin/sdkman-init.sh"; export PATH="$HOME/.sdkman/candidates/maven/current/bin:$PATH"; mvn --batch-mode --no-transfer-progress -Dtest=MenuIconTest test`
Expected: PASS (3 tests).

- [ ] **Step 6: Commit**

```bash
git add src/main/java/org/xpfarm/farmersmarket/menu/MenuAction.java src/main/java/org/xpfarm/farmersmarket/menu/MenuIcon.java src/test/java/org/xpfarm/farmersmarket/menu/MenuIconTest.java
git commit -m "feat(menu): MenuAction + MenuIcon pure value types (no itemBytes in icons)"
```

---

### Task 2: MenuScreen (pure)

The slot layout: given a page of listings plus the dashboard read-outs, produce the browse screen's `slot -> icon` map; and given one listing, the confirm screen's map. This is the whole UI structure, fully unit-tested.

**Files:**
- Create: `src/main/java/org/xpfarm/farmersmarket/menu/MenuScreen.java`
- Test: `src/test/java/org/xpfarm/farmersmarket/menu/MenuScreenTest.java`

**Interfaces:**
- Consumes: `MenuIcon`, `MenuAction`, `ListingRow`, `Diamonds`.
- Produces (all on `MenuScreen`):
  - Constants: `int PAGE_SIZE = 45`; slot constants `BALANCE_SLOT=45`, `POT_SLOT=46`, `DEPOSIT_SLOT=47`, `CLAIM_SLOT=48`, `CLOSE_SLOT=49`, `PREV_SLOT=52`, `NEXT_SLOT=53`; `String TITLE = "Market"`, `String CONFIRM_TITLE = "Confirm purchase"`.
  - `static Map<Integer, MenuIcon> browse(List<ListingRow> pageRows, int page, boolean hasPrev, boolean hasNext, String balanceLine, String potLine, int pendingCount)`
  - `static Map<Integer, MenuIcon> confirm(ListingRow row)`

- [ ] **Step 1: Write the failing test**

`src/test/java/org/xpfarm/farmersmarket/menu/MenuScreenTest.java`:

```java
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
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ] && source "$HOME/.sdkman/bin/sdkman-init.sh"; export PATH="$HOME/.sdkman/candidates/maven/current/bin:$PATH"; mvn --batch-mode --no-transfer-progress -Dtest=MenuScreenTest test`
Expected: FAIL — `MenuScreen` does not exist.

- [ ] **Step 3: Create `MenuScreen`**

`src/main/java/org/xpfarm/farmersmarket/menu/MenuScreen.java`:

```java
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
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ] && source "$HOME/.sdkman/bin/sdkman-init.sh"; export PATH="$HOME/.sdkman/candidates/maven/current/bin:$PATH"; mvn --batch-mode --no-transfer-progress -Dtest=MenuScreenTest test`
Expected: PASS (5 tests).

- [ ] **Step 5: Commit**

```bash
git add src/main/java/org/xpfarm/farmersmarket/menu/MenuScreen.java src/test/java/org/xpfarm/farmersmarket/menu/MenuScreenTest.java
git commit -m "feat(menu): MenuScreen pure browse + confirm slot layout"
```

---

### Task 3: Resolver `MENU` outcome + version bump + descriptor

Make bare `/market` resolve to a new `MENU` outcome (the text balance stays reachable via `/market balance`), and bump the version to `0.4.0`. Adding a real `Sub.MENU` keeps the resolver's existing invariant that a bare `/market` runs the same permission and console gates as a named subcommand — as a harmless consequence, `/market menu` also resolves.

**Files:**
- Modify: `pom.xml:9` (`<version>0.3.0</version>` -> `0.4.0`)
- Modify: `src/main/java/org/xpfarm/farmersmarket/command/MarketResolver.java` (add `Sub.MENU`, `Outcome.MENU`, default bare token, `case MENU`, `usage()`)
- Modify: `src/main/resources/plugin.yml` (usage line)
- Test: `src/test/java/org/xpfarm/farmersmarket/command/MarketResolverTest.java` (update two assertions, add one)
- Test: `src/test/java/org/xpfarm/farmersmarket/PluginDescriptorTest.java` (update the usage-string assertion)

**Interfaces:**
- Produces: `MarketResolver.Sub.MENU` (token `"menu"`, `USE_PERMISSION`, `needsPlayer = true`) and `MarketResolver.Outcome.MENU` (not an error outcome). A bare or `null` argument array resolves to `Outcome.MENU`.

- [ ] **Step 1: Update the resolver tests to the new expectation (failing)**

In `MarketResolverTest.java`, replace the body of `bareMarketMeansBalance` and rename it, and update `nullArgumentsMeanBalanceRatherThanAnException`:

```java
        @Test
        void bareMarketOpensTheMenu() {
            assertEquals(Outcome.MENU,
                    MarketResolver.resolve(new String[0], PLAYER, ORDINARY_PLAYER).outcome());
        }

        @Test
        void nullArgumentsMeanTheMenuRatherThanAnException() {
            assertEquals(Outcome.MENU,
                    MarketResolver.resolve(null, PLAYER, ORDINARY_PLAYER).outcome());
        }

        @Test
        void theMenuTokenResolvesToTheMenu() {
            assertEquals(Outcome.MENU,
                    MarketResolver.resolve(new String[] {"menu"}, PLAYER, ORDINARY_PLAYER).outcome());
        }
```

(Leave `aBareMarketStillChecksThePermission` and `bareMarketFromConsoleIsRefusedRatherThanCast` unchanged — `MENU` requires `USE_PERMISSION` and needs a player, so both still hold.)

- [ ] **Step 2: Run to verify failure**

Run: `[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ] && source "$HOME/.sdkman/bin/sdkman-init.sh"; export PATH="$HOME/.sdkman/candidates/maven/current/bin:$PATH"; mvn --batch-mode --no-transfer-progress -Dtest=MarketResolverTest test`
Expected: FAIL — `Outcome.MENU` does not exist (compile error), and the renamed tests reference it.

- [ ] **Step 3: Add `Sub.MENU` as the first subcommand**

In `MarketResolver.java`, add this constant at the very top of the `Sub` enum (immediately after `enum Sub {`, before `BALANCE`):

```java
        /** {@code /market menu}, and the meaning of a bare {@code /market}: opens the chest GUI. */
        MENU("menu", USE_PERMISSION, true),

```

- [ ] **Step 4: Add `Outcome.MENU`**

In the `Outcome` enum, add this constant at the top (immediately after `enum Outcome {`, before `UNKNOWN_SUBCOMMAND`):

```java
        /** Open the market chest-GUI menu. */
        MENU,

```

Leave `isError()` unchanged: `MENU` is an action, not an error.

- [ ] **Step 5: Default a bare invocation to the menu, and dispatch it**

In `resolve(...)`, change the default-token line from:

```java
        String[] tokens = args == null || args.length == 0 ? new String[] {Sub.BALANCE.token()} : args;
```

to:

```java
        String[] tokens = args == null || args.length == 0 ? new String[] {Sub.MENU.token()} : args;
```

Then add a `MENU` arm to the `switch (sub)` (place it first, before `case BALANCE`):

```java
            case MENU -> tokens.length > 1
                    ? tooMany(sub)
                    : new Resolution(Outcome.MENU, 0L, null);
```

Update the javadoc sentence just above `resolve` that reads "A bare {@code /market} resolves exactly as {@code /market balance} does" to name the menu instead:

```java
     * <p>A bare {@code /market} resolves exactly as {@code /market menu} does, permission check and
     * console check included, rather than short-circuiting to its own outcome -- a second path to
     * the same action is a second place for the permission check to be forgotten.
```

- [ ] **Step 6: Name `menu` in the usage line**

In `MarketResolver.usage()`, change the returned string to lead with `menu`:

```java
    public static String usage() {
        return "Usage: /market [menu | balance | deposit | withdraw | sell | browse | info | buy "
                + "| cancel | mine | claim | pot | bid | price | cancelbid | reload]";
    }
```

- [ ] **Step 7: Update `plugin.yml` usage and bump the version**

In `src/main/resources/plugin.yml`, change the `market:` command's `usage:` line to:

```yaml
    usage: /market [menu | balance | deposit | withdraw | sell | browse | info | buy | cancel | mine | claim | pot | bid | price | cancelbid | reload]
```

In `pom.xml`, change line 9 from `<version>0.3.0</version>` to:

```xml
    <version>0.4.0</version>
```

- [ ] **Step 8: Update the descriptor usage assertion**

In `PluginDescriptorTest.java`, update `marketUsageNamesTheSubcommandsThisBuildImplements` to expect the new string:

```java
        assertEquals("/market [menu | balance | deposit | withdraw | sell | browse | info | buy | "
                + "cancel | mine | claim | pot | bid | price | cancelbid | reload]",
                market.get("usage"));
```

- [ ] **Step 9: Run both affected test classes**

Run: `[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ] && source "$HOME/.sdkman/bin/sdkman-init.sh"; export PATH="$HOME/.sdkman/candidates/maven/current/bin:$PATH"; mvn --batch-mode --no-transfer-progress -Dtest=MarketResolverTest,PluginDescriptorTest test`
Expected: PASS. (If any other MarketResolverTest asserts a bare/`null` invocation is `BALANCE`, update it to `MENU` — only the two named in Step 1 should exist.)

- [ ] **Step 10: Commit**

```bash
git add pom.xml src/main/java/org/xpfarm/farmersmarket/command/MarketResolver.java src/main/resources/plugin.yml src/test/java/org/xpfarm/farmersmarket/command/MarketResolverTest.java src/test/java/org/xpfarm/farmersmarket/PluginDescriptorTest.java
git commit -m "feat(menu): bare /market resolves to MENU; bump 0.4.0"
```

---

### Task 4: MarketCommand — public delegators + MENU dispatch seam

Expose the three existing money/item handlers so the menu can reuse them verbatim, and route the `MENU` outcome to a settable opener (set at wiring time in Task 6). No new unit test: the `MENU` *resolution* is pinned by Task 3, and the *dispatch* is thin Bukkit wiring verified at gate 7a — the reviewer verifies it by reading.

**Files:**
- Modify: `src/main/java/org/xpfarm/farmersmarket/command/MarketCommand.java`

**Interfaces:**
- Consumes: existing private `buy(Player, long)`, `deposit(Player, long)` with `DEPOSIT_EVERYTHING`, `claim(Player)`.
- Produces (public, for the menu controller): `void openBuy(Player, long listingId)`, `void depositAll(Player)`, `void claimAll(Player)`, `void setMenuOpener(java.util.function.Consumer<Player>)`.

- [ ] **Step 1: Add the import**

Ensure `MarketCommand.java` imports `java.util.function.Consumer` (add alongside the other `java.util.function` imports):

```java
import java.util.function.Consumer;
```

- [ ] **Step 2: Add the menu-opener field**

Add a field beside the other final fields (after `reloadAction`), non-final because it is wired after construction to break the controller<->command cycle:

```java
    /**
     * Opens the chest-GUI menu for a player. Set once at enable time (after the menu controller is
     * built) via {@link #setMenuOpener}; a bare {@code /market} routes here. Left as a no-op-with-
     * message until wired, so a misordered enable degrades to a clear sentence rather than an NPE.
     */
    private Consumer<Player> menuOpener = player ->
            error(player, "The market menu is not available right now.");
```

- [ ] **Step 3: Add the setter and the three public delegators**

Add these methods (e.g. just after the constructor):

```java
    /** Wires the chest-GUI opener the {@code MENU} outcome dispatches to. Called once at enable. */
    public void setMenuOpener(Consumer<Player> menuOpener) {
        this.menuOpener = Objects.requireNonNull(menuOpener, "menuOpener");
    }

    /** Buys a listing exactly as {@code /market buy <id>} does; the menu's Confirm button calls this. */
    public void openBuy(Player player, long listingId) {
        buy(player, listingId);
    }

    /** Deposits every held diamond exactly as {@code /market deposit} does; the menu's button calls this. */
    public void depositAll(Player player) {
        deposit(player, DEPOSIT_EVERYTHING);
    }

    /** Claims everything owed exactly as {@code /market claim} does; the menu's button calls this. */
    public void claimAll(Player player) {
        claim(player);
    }
```

- [ ] **Step 4: Dispatch the `MENU` outcome**

In `onCommand`'s `switch (resolved.outcome())`, add a `MENU` arm (place it first, before `case BALANCE`):

```java
            case MENU -> menuOpener.accept((Player) sender);
```

- [ ] **Step 5: Build and run the full suite**

Run: `[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ] && source "$HOME/.sdkman/bin/sdkman-init.sh"; export PATH="$HOME/.sdkman/candidates/maven/current/bin:$PATH"; mvn --batch-mode --no-transfer-progress verify`
Expected: BUILD SUCCESS, all existing tests green (the new `MENU` case compiles and dispatches; nothing else changed behaviourally).

- [ ] **Step 6: Commit**

```bash
git add src/main/java/org/xpfarm/farmersmarket/command/MarketCommand.java
git commit -m "feat(menu): expose buy/deposit/claim delegators + MENU dispatch seam"
```

---

### Task 5: MenuHolder + MarketMenuView (Bukkit shell)

The inventory identity + renderer: a custom `InventoryHolder` that both identifies our menus and carries the click context, and a view that builds a sanitized Bukkit inventory from a `slot -> MenuIcon` map. No unit test (Bukkit types have no server in the test JVM and the project introduces no MockBukkit); verified by compilation here and at gate 7a in Task 6. The reviewer verifies correctness by reading — especially that `toItem` builds a fresh `ItemStack(material)` and never touches any listing bytes.

**Files:**
- Create: `src/main/java/org/xpfarm/farmersmarket/menu/MenuHolder.java`
- Create: `src/main/java/org/xpfarm/farmersmarket/menu/MarketMenuView.java`

**Interfaces:**
- Consumes: `MenuIcon`, `MenuAction`; Bukkit `Inventory`, `InventoryHolder`, `ItemStack`, `Material`, `Bukkit`; Adventure `Component`, `NamedTextColor`, `TextDecoration`.
- Produces:
  - `MenuHolder implements InventoryHolder` with `enum Kind { BROWSE, CONFIRM }`, ctor `MenuHolder(Kind, int page, long targetListingId, Map<Integer, MenuAction>)`, and accessors `Kind kind()`, `int page()`, `long targetListingId()`, `MenuAction actionAt(int slot)`.
  - `MarketMenuView` with ctor `MarketMenuView(Logger)` and `void open(Player player, String title, int rows, MenuHolder.Kind kind, int page, long targetListingId, Map<Integer, MenuIcon> icons)`.

- [ ] **Step 1: Create `MenuHolder`**

`src/main/java/org/xpfarm/farmersmarket/menu/MenuHolder.java`:

```java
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

    /** The browse page this holder shows; {@code 0} for a confirm screen. */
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
```

- [ ] **Step 2: Create `MarketMenuView`**

`src/main/java/org/xpfarm/farmersmarket/menu/MarketMenuView.java`:

```java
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
```

- [ ] **Step 3: Build to verify it compiles**

Run: `[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ] && source "$HOME/.sdkman/bin/sdkman-init.sh"; export PATH="$HOME/.sdkman/candidates/maven/current/bin:$PATH"; mvn --batch-mode --no-transfer-progress verify`
Expected: BUILD SUCCESS (no new tests; existing suite still green).

- [ ] **Step 4: Commit**

```bash
git add src/main/java/org/xpfarm/farmersmarket/menu/MenuHolder.java src/main/java/org/xpfarm/farmersmarket/menu/MarketMenuView.java
git commit -m "feat(menu): MenuHolder identity + MarketMenuView sanitized renderer"
```

---

### Task 6: Controller + listener + wiring + gate 7a

The brain and the event seam, wired into `onEnable`, then runtime-verified end to end. The controller opens the browse screen (async reads -> main thread -> render), routes clicks, and delegates every money/item action to the `MarketCommand` handlers from Task 4. No unit test (all Bukkit); verified by compilation and gate 7a.

**Files:**
- Create: `src/main/java/org/xpfarm/farmersmarket/menu/MarketMenuController.java`
- Create: `src/main/java/org/xpfarm/farmersmarket/menu/MarketMenuListener.java`
- Modify: `src/main/java/org/xpfarm/farmersmarket/FarmersMarketPlugin.java` (`onEnable` wiring, ~lines 140-146)

**Interfaces:**
- Consumes: `MenuScreen`, `MenuHolder`, `MarketMenuView`, `MenuAction`; `MarketCommand.openBuy/depositAll/claimAll`; `MarketService.browse(String, int, int)`, `.findListing(long)`, `.communityPotBalance()`, `.pendingFor(UUID)`; `Ledger.balance(UUID)`; `MarketResolver.messageFor(MarketException.Reason)`; Bukkit `Plugin`, `Player`, event types.
- Produces: `MarketMenuController` with ctor `(Plugin, Ledger, MarketService, MarketCommand)` and `void open(Player)` (+ package-private `handleClick(Player, MenuHolder, int slot)`); `MarketMenuListener implements Listener` with ctor `(MarketMenuController)`.

- [ ] **Step 1: Create `MarketMenuController`**

`src/main/java/org/xpfarm/farmersmarket/menu/MarketMenuController.java`:

```java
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
 */
public final class MarketMenuController {

    private final Plugin plugin;
    private final Logger log;
    private final Ledger ledger;
    private final MarketService market;
    private final MarketCommand commands;
    private final MarketMenuView view;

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

    private void openBrowse(Player player, int page) {
        UUID id = player.getUniqueId();
        // Page the listings at exactly PAGE_SIZE (so the DB offset advances contiguously), and
        // learn whether a next page exists with a separate one-row probe of page+1 -- fetching
        // PAGE_SIZE+1 here would make browse's own offset jump by that width and skip a listing
        // at every page boundary.
        CompletableFuture<List<ListingRow>> pageF = market.browse(null, page, MenuScreen.PAGE_SIZE);
        CompletableFuture<List<ListingRow>> nextProbeF = market.browse(null, page + 1, 1);
        CompletableFuture<Diamonds> potF = market.communityPotBalance();
        CompletableFuture<Diamonds> balanceF = ledger.balance(id);
        CompletableFuture<List<PendingItemRow>> pendingF = market.pendingFor(id);

        CompletableFuture.allOf(pageF, nextProbeF, potF, balanceF, pendingF)
                .whenComplete((ignored, failure) -> onMain(id, () -> {
                    Player online = plugin.getServer().getPlayer(id);
                    if (online == null) {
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
                }));
    }

    private void openConfirm(Player player, long listingId) {
        UUID id = player.getUniqueId();
        market.findListing(listingId).whenComplete((found, failure) -> onMain(id, () -> {
            Player online = plugin.getServer().getPlayer(id);
            if (online == null) {
                return;
            }
            if (failure != null || found.isEmpty() || found.get().status() != ListingStatus.ACTIVE) {
                online.sendMessage(text("That listing is no longer available.", NamedTextColor.RED));
                openBrowse(online, 1);
                return;
            }
            view.open(online, MenuScreen.CONFIRM_TITLE, 1, MenuHolder.Kind.CONFIRM, 0,
                    listingId, MenuScreen.confirm(found.get()));
        }));
    }

    /** Routes one click. Runs on the main thread (the listener is a main-thread event). */
    void handleClick(Player player, MenuHolder holder, int slot) {
        MenuAction action = holder.actionAt(slot);
        if (action == null) {
            return;
        }
        if (action instanceof MenuAction.Buy buy) {
            openConfirm(player, buy.listingId());
            return;
        }
        if (action instanceof MenuAction.Confirm confirm) {
            // The command's buy is atomic and reports LISTING_UNAVAILABLE itself if the listing
            // vanished since the confirm screen opened; no pre-check needed here.
            commands.openBuy(player, confirm.listingId());
            openBrowse(player, 1);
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
            case CANCEL -> openBrowse(player, holder.page());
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
```

Note for the implementer: the controller performs no reason-to-message mapping — buy feedback (including the "no longer available" and insufficient-funds sentences) is produced inside `MarketCommand.openBuy`, which already owns the `MarketException` → text mapping. That is why neither `MarketException` nor `MarketResolver` is imported here.

- [ ] **Step 2: Create `MarketMenuListener`**

`src/main/java/org/xpfarm/farmersmarket/menu/MarketMenuListener.java`:

```java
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
}
```

- [ ] **Step 3: Wire it into `onEnable`**

In `FarmersMarketPlugin.java`, find the block (around lines 140-146):

```java
            MarketCommand marketCommand =
                    new MarketCommand(this, ledger, market, this::config, this::reload);
            command.setExecutor(marketCommand);
            command.setTabCompleter(marketCommand);

            getServer().getPluginManager().registerEvents(this, this);
```

Replace it with:

```java
            MarketCommand marketCommand =
                    new MarketCommand(this, ledger, market, this::config, this::reload);
            MarketMenuController menuController =
                    new MarketMenuController(this, ledger, market, marketCommand);
            marketCommand.setMenuOpener(menuController::open);
            command.setExecutor(marketCommand);
            command.setTabCompleter(marketCommand);

            getServer().getPluginManager().registerEvents(this, this);
            getServer().getPluginManager().registerEvents(
                    new MarketMenuListener(menuController), this);
```

Add the imports near the other `org.xpfarm.farmersmarket.*` imports:

```java
import org.xpfarm.farmersmarket.menu.MarketMenuController;
import org.xpfarm.farmersmarket.menu.MarketMenuListener;
```

- [ ] **Step 4: Build the full suite**

Run: `[ -s "$HOME/.sdkman/bin/sdkman-init.sh" ] && source "$HOME/.sdkman/bin/sdkman-init.sh"; export PATH="$HOME/.sdkman/candidates/maven/current/bin:$PATH"; mvn --batch-mode --no-transfer-progress verify`
Expected: BUILD SUCCESS; all existing tests plus the new `MenuIconTest`/`MenuScreenTest` green.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/org/xpfarm/farmersmarket/menu/MarketMenuController.java src/main/java/org/xpfarm/farmersmarket/menu/MarketMenuListener.java src/main/java/org/xpfarm/farmersmarket/FarmersMarketPlugin.java
git commit -m "feat(menu): controller + listener + onEnable wiring"
```

- [ ] **Step 6: Gate 7a — runtime verification on a disposable stack**

Build the shaded jar and boot a single-plugin disposable Legendary stack, then drive it over RCON. Use the project's `scripts/test-stack.sh` (wraps `xpfarm-plugin-toolkit/bin/xpfarm-test-stack up/rcon/logs/down`), matching how 0.2.0/0.3.0 gate 7a were run.

Verify, and record the evidence in `docs/PLUGIN_CHECKLIST.md` §7a:
- The plugin enables cleanly (no stacktrace) and `database ready at … (schema version 3)` still appears — this milestone adds no migration.
- `/market` (bare) opens a 6-row chest titled "Market" with the bottom-row controls present.
- With at least one active listing (list one first via `/market sell <price>` while holding an item, from a second account or a prior state), the listing appears as an icon; clicking it opens the "Confirm purchase" screen; Confirm buys it and the browse screen reopens without it.
- The Deposit-all and Claim-all buttons run their existing flows (same chat output as `/market deposit` / `/market claim`).
- Prev/Next appear only when another page exists. Verify with the listing volume actually available: with ≤45 listings neither arrow shows; if you can reach >45 active listings, Next appears on page 1 and Prev on page 2. Do not lower `PAGE_SIZE` to force it — note the volume you tested at.
- Clicking a listing does not let you remove the icon item (the click is cancelled).

The Bedrock/Geyser join and the #3001 heavy-NBT confirmation are gate 12 (Carmelo's live play-test on `play.xpfarm.org`), not gate 7a. Note that hand-off in the checklist.

- [ ] **Step 7: Commit the checklist evidence**

```bash
git add docs/PLUGIN_CHECKLIST.md
git commit -m "docs(m3): gate 7a runtime verification for the market menu (0.4.0)"
```

---

## After the tasks

Once all six tasks are complete and committed, the SDD flow continues to the **whole-branch review** (dispatch the final code-reviewer on the full branch diff), then **superpowers:finishing-a-development-branch**. Release (gates 8/9), updater re-verification (gate 10 — the manifest entry is unpinned and already resolves the latest, so likely no change), deploy-readiness (gate 11), and the live play-test (gate 12) follow the same path 0.3.0 took.
