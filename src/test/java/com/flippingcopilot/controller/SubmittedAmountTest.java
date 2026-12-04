package com.flippingcopilot.controller;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class SubmittedAmountTest {
    @Test
    public void matchingEnterSurvivesTickBoundaryUntilPriceUpdates() {
        GrandExchange.SubmittedAmount price = new GrandExchange.SubmittedAmount();
        price.set(171, 175, 102);
        assertEquals(171, price.resolve(175, 171, 102));
        assertEquals(171, price.resolve(175, 171, 103));
        assertEquals(171, price.resolve(171, 171, 103));
        assertEquals(175, price.resolve(175, 171, 103));
    }

    @Test
    public void matchingSubmissionYieldsToDifferentUpdateOrMissingEcho() {
        GrandExchange.SubmittedAmount price = new GrandExchange.SubmittedAmount();
        price.set(171, 175, 102);
        assertEquals(174, price.resolve(174, 171, 103));
        assertEquals(175, price.resolve(175, 171, 103));
        price.set(171, 175, 105);
        assertEquals(175, price.resolve(175, 171, 107));
    }

    @Test
    public void wrongSubmissionBlocksEvenWhenOldPriceLooksCorrect() {
        GrandExchange.SubmittedAmount price = new GrandExchange.SubmittedAmount();
        price.set(175, 171, 102);
        assertEquals(175, price.resolve(171, 171, 104));
        price.set(171, 175, 105);
        assertEquals(171, price.resolve(175, 171, 105));
    }
}
