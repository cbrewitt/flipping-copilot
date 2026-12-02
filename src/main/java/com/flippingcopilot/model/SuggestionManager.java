package com.flippingcopilot.model;

import lombok.*;

import javax.inject.Singleton;
import java.time.Instant;

@Singleton
@Getter
@Setter
public class SuggestionManager {

    private volatile boolean suggestionNeeded;
    private volatile boolean suggestionRequestInProgress;
    private volatile boolean graphDataReadingInProgress;
    private volatile boolean suggestionRefreshPending;
    private final int[] slotRevisions = new int[StatusOfferList.NUM_SLOTS];
    private final Suggestion.SlotEstimate[] slotEstimates = new Suggestion.SlotEstimate[StatusOfferList.NUM_SLOTS];

    private int[] pendingSlotRevisions;

    public int[] requestSlotEstimates() {
        pendingSlotRevisions = slotRevisions.clone();
        return pendingSlotRevisions;
    }

    public void invalidateSlot(int slot) {
        slotRevisions[slot]++;
        slotEstimates[slot] = null;
    }

    public void updateSlotEstimates(int[] requested, Suggestion suggestion) {
        if (requested != pendingSlotRevisions) return;
        for (int i = 0; i < requested.length; i++) {
            if (requested[i] == slotRevisions[i]) slotEstimates[i] = suggestion == null ? null : suggestion.slotEstimates[i];
        }
    }

    private Instant lastFailureAt;
    private HttpResponseException suggestionError;
    private Suggestion suggestion;
    private Instant suggestionReceivedAt;
    private int lastOfferSubmittedTick = -1;

    // these two variables get set based on the current suggestion when the confirm offer button is clicked.
    // this allows us to track on the subsequent offer events whether the offer originates from a copilot suggestion
    // this flag can then eventually be propagated onto each transaction and can be used by the server to
    // determine which items in the inventory were bought based upon copilot suggestions and which are not
    private int suggestionItemIdOnOfferSubmitted = -1;
    private OfferStatus suggestionOfferStatusOnOfferSubmitted = null;


    public volatile int suggestionsDelayedUntil = 0;

    public void setSuggestion(Suggestion suggestion) {
        this.suggestion = suggestion;
        suggestionReceivedAt = Instant.now();

    }

    public void setSuggestionError(HttpResponseException error) {
        this.suggestionError = error;
        lastFailureAt= Instant.now();
    }

    public void reset() {
        pendingSlotRevisions = null;
        for (int i = 0; i < slotEstimates.length; i++) invalidateSlot(i);
        suggestionRequestInProgress = false;
        graphDataReadingInProgress = false;
        suggestionNeeded = false;
        suggestionRefreshPending = false;
        suggestion = null;
        suggestionReceivedAt = null;
        lastFailureAt = null;
        lastOfferSubmittedTick = -1;
        suggestionError = null;
        suggestionItemIdOnOfferSubmitted = -1;
        suggestionOfferStatusOnOfferSubmitted = null;
    }

    public boolean suggestionOutOfDate() {
        Instant tenSecondsAgo = Instant.now().minusSeconds(10L);
        if (suggestionReceivedAt == null || tenSecondsAgo.isAfter(suggestionReceivedAt)) {
            return lastFailureAt == null || tenSecondsAgo.isAfter(lastFailureAt);
        }
        return false;
    }

    public boolean suggestionVeryOutOfDate() {
        return suggestionReceivedAt != null && Instant.now().minusSeconds(60L).isAfter(suggestionReceivedAt);
    }
}
