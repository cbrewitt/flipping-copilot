package com.flippingcopilot.model;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class CopilotLoginStateTest {

    @Test
    public void addsAnAccountAndLeavesAKnownOneAlone() {
        CopilotLoginState empty = new CopilotLoginState();
        CopilotLoginState added = empty.withAccount(7, "Old Name", Market.OSRS);

        assertNotSame(empty, added);
        assertTrue(empty.accountIds().isEmpty());
        assertEquals(Integer.valueOf(7), added.getAccountId("Old Name"));
        assertEquals("Old Name", added.getDisplayName(7));
        assertTrue(added.historyAccounts.get(Market.OSRS).contains(7));
        assertSame(added, added.withAccount(7, "Old Name", Market.OSRS));
    }

    @Test
    public void aKnownAccountTakesItsNewDisplayName() {
        CopilotLoginState state = new CopilotLoginState()
                .withAccount(7, "Old Name", Market.OSRS)
                .withAccount(8, "Other", Market.OSRS)
                .withAccount(7, "New Name", Market.OSRS);

        assertEquals(Integer.valueOf(7), state.getAccountId("New Name"));
        assertEquals("New Name", state.getDisplayName(7));
        assertEquals(Integer.valueOf(-1), state.getAccountId("Old Name"));
        assertEquals(Integer.valueOf(8), state.getAccountId("Other"));
        assertEquals(2, state.historyAccounts.get(Market.OSRS).size());
    }

    @Test
    public void aNameAnotherAccountNowHasStaysWithThatAccount() {
        // Account 8 took the name account 7 used to have, before 7 reported its own new name.
        CopilotLoginState state = new CopilotLoginState()
                .withAccount(7, "Shared", Market.OSRS)
                .withAccount(8, "Shared", Market.OSRS)
                .withAccount(7, "Renamed", Market.OSRS);

        assertEquals(Integer.valueOf(8), state.getAccountId("Shared"));
        assertEquals(Integer.valueOf(7), state.getAccountId("Renamed"));
    }

    @Test
    public void anAccountIsListedPerMarket() {
        CopilotLoginState state = new CopilotLoginState().withAccount(7, "Name", Market.OSRS);
        assertFalse(state.historyAccounts.containsKey(Market.HC));

        state = state.withAccount(7, "Name", Market.HC);
        assertTrue(state.historyAccounts.get(Market.HC).contains(7));
        assertTrue(state.historyAccounts.get(Market.OSRS).contains(7));
    }
}
