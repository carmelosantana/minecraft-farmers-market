# Farmers Market — M3 Market Menu (v0.4.0) Design

**Status:** Approved 2026-08-16
**Ships as:** 0.4.0
**Supersedes/relates:** builds on M1 foundation and M2 (unique market + commodity exchange). See
`docs/superpowers/specs/2026-07-21-farmers-market-design.md`.

## Goal

A tap-only chest-GUI front-end over the market that any player — Java or Bedrock (via Geyser) — can
open with `/market`, to see their money, browse live listings, and buy an item with a confirmation
step. It is **pure UI over existing `MarketService`/`Ledger` calls — no new economy logic.**

## Decisions locked during brainstorming

1. **Approach: own it, chest-GUI, Geyser-translated.** Not pizza-reuse (Approach 2) and not a
   copied render layer (Approach 3). A server-side chest inventory is translated to Bedrock
   automatically by Geyser, so no Floodgate, no Cumulus, no dependency on `xpfarm-pizza`. Native
   Bedrock touch-forms are a deliberate *later* milestone; that is the moment a shared
   `xpfarm-menu-kit` extraction would be justified (rule of three), not now for a single consumer.
2. **Scope: dashboard + browse/buy only.** Every action is one tap with **no free numeric input**.
   Withdraw, commodity bid/market-sell from the menu, search/filter, and price charts are out of
   scope (they need numeric or multi-field input, which a chest GUI cannot take).
3. **Entry point: bare `/market` opens the GUI.** The old text balance readout moves to the
   already-existing `/market balance` subcommand.
4. **Buy tap: confirm screen first.** Tapping a listing opens a small confirm screen before any
   diamonds move.

## Why this is low-risk

- **Geyser #3001 (heavy-NBT icons breaking Bedrock inventory translation) is structurally avoided.**
  `ListingRow` already carries lightweight display fields — `materialKey`, `displayName`, `summary`,
  `amount`, `priceDust` — *separately* from the heavy `itemBytes` blob. Menu icons are built from the
  lightweight fields only; `itemBytes` is decoded solely on an actual purchase/delivery, never as a
  browse icon. A unit test enforces that the icon builder never touches `itemBytes`.
- **No new money paths.** The menu calls existing verified methods (`browse`, `findListing`, `buy`,
  `communityPotBalance`, `pendingFor`, `claimOne`, and `Ledger` for balance/deposit-all). The
  overflow-safe, atomic transaction boundaries already exist and are untouched.
- **Pagination already exists.** `MarketService.browse(materialLike, page, pageSize)` is paginated;
  menu paging maps straight onto it.

## Architecture

A new self-contained `menu/` package under `org.xpfarm.farmersmarket.menu`, following the
codebase's existing split: a **pure, Bukkit-free core** (unit-testable, like `MarketMath` /
`CommodityMath`) plus a **thin Bukkit shell** (verified at runtime, like the command layer).

### Components

- **`MenuLayout`** *(pure, Bukkit-free)* — slot math. Given listing count, current page, and page
  size (45), computes: which slots (0–44) hold listings on this page, where the bottom-row
  dashboard/nav buttons go (45–53), the total page count, and whether prev/next are enabled.
  Boundary logic (empty listings, exact-multiple-of-page-size, last page) lives here and is fully
  unit-tested.

- **`MenuIcon`** *(pure value)* — what a slot shows: a material name (`String`), a display name,
  lore lines, and an **action tag**. The action tag is a sealed interface:
  - `Buy(long listingId)` — a listing icon
  - `ClaimAll`
  - `DepositAll`
  - `PageNext` / `PagePrev`
  - `Confirm(long listingId)` / `Cancel`
  - `Close`
  - `Noop` — display-only (balance, pot, spacers)

  A `MenuIcon` for a listing is built from a `ListingRow` using **only** `materialKey`,
  `displayName`, `summary`, `amount`, `priceDust` — never `itemBytes`.

- **`MarketMenuView`** *(Bukkit adapter)* — turns an ordered set of `MenuIcon`s into a Bukkit
  `Inventory` of sanitized `ItemStack`s (material + display name + lore only) and opens it for the
  player. A custom `InventoryHolder` implementation **is** the open session: it carries the
  slot→action-tag map, so a click resolves in O(1) and our inventory is identified by holder
  identity — never by matching the title string.

- **`MarketMenuController`** *(orchestration)* — the brain. Opens the browse screen (async fetch →
  main-thread build/open), handles a resolved click by dispatching the action, drives the confirm
  screen, and re-renders after an action. Holds no Bukkit event types itself beyond
  `Player`/`Inventory`; testable seams are pushed into `MenuLayout`/`MenuIcon`.

  **Actions delegate to existing handlers — the menu adds no money or inventory logic:**
  - `DepositAll` and `ClaimAll` call the *existing* `MarketCommand` handlers (deposit-everything and
    `claimNext`). Those handlers already carry the careful claim-before-deliver, re-hold-if-full,
    decode-guard, and compensation logic; the menu must not duplicate it. This requires exposing
    small public entry points on `MarketCommand` (e.g. `depositAll(Player)`, `claimAll(Player)`)
    that both the text command and the menu call.
  - `Buy`/`Confirm` calls `MarketService.findListing` (freshness) then `MarketService.buy` — the
    same atomic, overflow-safe path the text `buy` subcommand uses.
  - Balance and pot are read via `Ledger` / `MarketService.communityPotBalance` for display only.

- **`MarketMenuListener`** *(Bukkit)* — registered at `onEnable`. On `InventoryClickEvent`: if the
  clicked inventory's holder is ours, **cancel the event** (no item ever moves) and route the slot
  to the controller; otherwise ignore. On `InventoryCloseEvent`: clear the player's session.

### Screens & layout (double chest, 54 slots)

- **Slots 0–44 — listings.** One icon per listing on the current page (page size 45). Icon =
  listing material; name line = `displayName`; lore = `amount ×`, price in diamonds (from
  `priceDust`), and seller. Click → **confirm screen**.
- **Slots 45–53 — bottom row dashboard/nav:**
  - Balance (display only, `Noop`) — your market balance in the lore.
  - Community pot (display only, `Noop`).
  - Deposit all (`DepositAll`).
  - Claim all (`ClaimAll`) — lore shows pending count. When zero pending, the slot shows an inert
    placeholder (a `Noop` icon) so the layout stays fixed rather than shifting other buttons.
  - Gray-glass spacers (`Noop`) for the remaining fixed slots.
  - Close (`Close`).
  - ◀ Prev (`PagePrev`) / Next ▶ (`PageNext`) — shown only when such a page exists.
- **Confirm screen** — a small separate inventory. The item icon centered; a **Confirm** (green,
  `Confirm(listingId)`) and a **Cancel** (`Cancel`, returns to browse). Its holder carries the
  target `listingId`. Confirm → re-fetch `findListing(id)` → if still ACTIVE, `buy()` → feedback →
  reopen refreshed browse; if gone/non-ACTIVE, "no longer available" → reopen browse.

## Data flow & the one real hazard

Every `MarketService`/`Ledger` method returns a `CompletableFuture` completed off the main thread,
and Bukkit inventories **must** be created/opened/modified on the main thread. Therefore:

- **Render:** async fetch (e.g. `browse` + `communityPotBalance` + balance) → hop to the main thread
  via the Bukkit scheduler → build and open the inventory.
- **Action:** main-thread click → cancel event → async `buy`/`deposit`/`claim` → hop back to the
  main thread → feedback + re-render.

This is the same future-to-main-thread bridge the command layer already uses. **Every main-thread
hop is guarded** by "is the player still online and still holding our menu?" — this handles logoff
and closing the menu while a fetch is in flight.

## Error handling

- **Listing sold / expired / cancelled by confirm time** → `findListing` returns empty or a
  non-ACTIVE row → "that listing is no longer available," reopen browse. A listing's price is
  immutable once listed, so the *only* race is its disappearance — there is no price-change case.
- **Insufficient balance** → surfaced from `buy()`'s existing outcome → message, menu stays open.
- **Claim all with a full inventory** → the menu delegates to the *existing* command claim flow
  (`claimNext`), which already checks space before each row, re-holds any item that will not fit,
  guards against corrupt rows, and reports a running claimed count. The menu adds nothing here — it
  reuses that behavior verbatim and re-renders the updated pending count afterward.
- **Console sender** → the menu is players-only (like `bid`/`cancelbid`); console keeps every text
  subcommand (`/market pot`, `/market browse`, …).
- **Rapid/double clicks** → the event is always cancelled; a second `buy` of the same listing
  returns the existing "not available" outcome. No inventory dupe is possible.
- **Geyser #3001** → structurally impossible: icons never decode `itemBytes`; a unit test enforces
  it.

## Command wiring

- `MarketResolver`: bare `/market` (no args) now resolves to a new `MENU` outcome instead of
  `BALANCE`. `/market balance` continues to resolve to `BALANCE` (the text readout). All other
  subcommands unchanged. `plugin.yml` usage/description updated to mention the menu.
- `FarmersMarketPlugin.onEnable`: construct the `MarketMenuController` and register
  `MarketMenuListener`.

## Testing

- **Pure unit tests (no server):**
  - `MenuLayout`: pagination boundaries (0 listings, 1 listing, exactly 45, 46, last-page partial),
    slot assignment, prev/next enablement, total page count.
  - `MenuIcon` builder from `ListingRow`: correct material/name/lore/action **and** the invariant
    that it never reads `itemBytes`.
  - Action-tag resolution: a slot maps to the expected action.
- **Thin Bukkit shell** (`MarketMenuView`, `MarketMenuListener`): left to runtime verification,
  mirroring how the command layer is verified — no MockBukkit is introduced (the project's existing
  tests are all pure).
- **Gate 7a (disposable Legendary stack, RCON + Java client if available):** open `/market`, buy a
  listing through the confirm screen, paginate, deposit-all, claim.
- **Gate 12 / live play-test (Carmelo, on `play.xpfarm.org`):** a Bedrock join confirming Geyser
  renders the chest correctly and the sanitized icons do not trip #3001. This is the milestone where
  the deferred Bedrock/Geyser assumptions are finally exercised on a real device.

## Version

Feature release → **0.4.0**.

## Out of scope for v1 (YAGNI)

Withdraw, commodity bid/market-sell from the menu, search/filter box, price charts, native Bedrock
Cumulus touch-forms. These form the next milestone; native forms are where reusing pizza's render
layer (or extracting a shared `xpfarm-menu-kit`) returns to the table.
