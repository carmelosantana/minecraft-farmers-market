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
