package com.flippingcopilot.model;

import com.flippingcopilot.util.ProtoUtils;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SuggestionTest {

    @Test
    public void onlyBuyDumpSuggestionsFlashHighlights() {
        assertTrue(suggestion(SuggestionType.BUY, true).isBuyDumpSuggestion());

        assertFalse(suggestion(SuggestionType.BUY, false).isBuyDumpSuggestion());
        assertFalse(suggestion(SuggestionType.MODIFY_BUY, true).isBuyDumpSuggestion());
        assertFalse(suggestion(SuggestionType.SELL, true).isBuyDumpSuggestion());
        assertFalse(suggestion(SuggestionType.MODIFY_SELL, true).isBuyDumpSuggestion());
        assertFalse(suggestion(SuggestionType.ABORT, true).isBuyDumpSuggestion());
    }

    @Test
    public void waitResponseRefreshesOnlySlotsStillOnTheSameOffer() {
        byte[] first = ProtoUtils.encodeMessage(out -> out.writeInt64(2, 0));
        byte[] last = ProtoUtils.encodeMessage(out -> {
            out.writeInt32(1, 7);
            out.writeInt64(2, -100);
            out.writeDouble(3, 1800);
        });
        Suggestion batch = Suggestion.decodeProto(ProtoUtils.encodeMessage(out -> {
            out.writeInt32(3, SuggestionType.WAIT.protoInt());
            out.writeByteArray(20, first);
            out.writeByteArray(20, last);
        }));
        SuggestionManager manager = new SuggestionManager();
        int[] revisions = manager.requestSlotEstimates();
        manager.updateSlotEstimates(revisions, batch);
        assertEquals(Long.valueOf(0), manager.getSlotEstimates()[0].profit);
        assertNull(manager.getSlotEstimates()[0].duration);
        assertEquals(Long.valueOf(-100), manager.getSlotEstimates()[7].profit);
        assertEquals(Double.valueOf(1800), manager.getSlotEstimates()[7].duration);

        manager.invalidateSlot(7);
        manager.updateSlotEstimates(revisions, batch);
        assertNull(manager.getSlotEstimates()[7]);
        assertEquals(Long.valueOf(0), manager.getSlotEstimates()[0].profit);
        int[] newerRequest = manager.requestSlotEstimates();
        manager.updateSlotEstimates(newerRequest, null);
        manager.updateSlotEstimates(revisions, batch);
        assertNull(manager.getSlotEstimates()[0]);
        manager.reset();
        manager.updateSlotEstimates(newerRequest, batch);
        assertNull(manager.getSlotEstimates()[0]);
    }

    private static Suggestion suggestion(SuggestionType type, boolean isDumpAlert) {
        Suggestion suggestion = new Suggestion();
        suggestion.setType(type);
        suggestion.setDumpAlert(isDumpAlert);
        return suggestion;
    }
}
