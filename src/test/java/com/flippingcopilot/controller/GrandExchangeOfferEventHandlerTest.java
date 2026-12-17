package com.flippingcopilot.controller;

import com.flippingcopilot.model.SavedOffer;
import com.flippingcopilot.model.Transaction;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.WireFormat;
import net.runelite.api.GrandExchangeOfferState;
import org.junit.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class GrandExchangeOfferEventHandlerTest {
    private static SavedOffer buy(int filled) {
        SavedOffer offer = new SavedOffer();
        offer.setState(filled == 100 ? GrandExchangeOfferState.BOUGHT : GrandExchangeOfferState.BUYING);
        offer.setItemId(4151);
        offer.setPrice(950);
        offer.setTotalQuantity(100);
        offer.setQuantitySold(filled);
        offer.setSpent(filled * 700L);
        return offer;
    }

    private static Map<Integer, Long> fields(Transaction transaction) throws IOException {
        CodedInputStream in = CodedInputStream.newInstance(transaction.encodeProto());
        Map<Integer, Long> values = new HashMap<>();
        for (int tag; (tag = in.readTag()) != 0;) {
            if (WireFormat.getTagWireType(tag) == WireFormat.WIRETYPE_VARINT) {
                values.put(WireFormat.getTagFieldNumber(tag), in.readInt64());
            } else {
                in.skipField(tag);
            }
        }
        return values;
    }

    @Test
    public void partialFillSendsDeltaAndCumulativeProgress() throws IOException {
        Transaction tx = GrandExchangeOfferEventHandler.inferTransaction(3, buy(37), buy(17), true, false);
        Map<Integer, Long> values = fields(tx);
        assertEquals(20L, values.get(6).longValue());
        assertEquals(14000L, values.get(12).longValue());
        assertEquals(3L, values.get(13).longValue());
        assertEquals(100L, values.get(14).longValue());
        assertEquals(37L, values.get(15).longValue());
        assertEquals(1L, values.get(16).longValue());
        assertEquals(0L, values.get(17).longValue());
    }

    @Test
    public void immediateCompletionIncludesInactiveOfferInSlotZero() throws IOException {
        Transaction tx = GrandExchangeOfferEventHandler.inferTransaction(0, buy(100), null, false, false);
        Map<Integer, Long> values = fields(tx);
        assertEquals(0L, values.get(13).longValue());
        assertEquals(100L, values.get(14).longValue());
        assertEquals(100L, values.get(15).longValue());
        assertEquals(0L, values.get(16).longValue());
        assertEquals(1L, values.get(17).longValue());
    }

    @Test
    public void oldQueuedTransactionOmitsOfferFields() throws IOException {
        Transaction tx = GrandExchangeOfferEventHandler.inferTransaction(2, buy(37), null, false, false);
        tx.setAmountTotal(0);
        assertTrue(fields(tx).keySet().stream().noneMatch(field -> field >= 13));
    }
}
