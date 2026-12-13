/*
 * FarmersMarket - unit tests for MenuRequestGate.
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class MenuRequestGateTest {

    private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

    /** A burst of clicks while one read is in flight submits nothing more; only the last replays. */
    @Test
    void aBurstWhileInFlightCoalescesToTheLatestRequest() {
        MenuRequestGate<Integer> gate = new MenuRequestGate<>();

        assertTrue(gate.tryStart(ALICE, 1));
        for (int page = 2; page <= 50; page++) {
            assertFalse(gate.tryStart(ALICE, page), "page " + page + " must not be submitted");
        }

        assertEquals(50, gate.finish(ALICE));
        assertFalse(gate.tryStart(ALICE, 99), "the replayed request is still in flight");
        assertEquals(99, gate.finish(ALICE));
        assertNull(gate.finish(ALICE));
        assertTrue(gate.tryStart(ALICE, 1), "free again once settled with nothing deferred");
    }

    @Test
    void playersAreIndependent() {
        MenuRequestGate<Integer> gate = new MenuRequestGate<>();

        assertTrue(gate.tryStart(ALICE, 1));
        assertTrue(gate.tryStart(BOB, 1));
    }

    @Test
    void forgetDropsTheDeferredRequestAndFreesThePlayer() {
        MenuRequestGate<Integer> gate = new MenuRequestGate<>();
        gate.tryStart(ALICE, 1);
        gate.tryStart(ALICE, 2);

        gate.forget(ALICE);

        assertNull(gate.finish(ALICE));
        assertTrue(gate.tryStart(ALICE, 3));
    }
}
