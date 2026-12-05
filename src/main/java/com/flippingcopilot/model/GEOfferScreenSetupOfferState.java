package com.flippingcopilot.model;

import lombok.AllArgsConstructor;

@AllArgsConstructor
public class GEOfferScreenSetupOfferState {

    public final String offerType;
    public final int currentItemId;
    public final long offerPrice;
    public final int offerQuantity;
    public final boolean searchOpen;
    public final boolean offerDetailsCorrect;
    public final boolean allowLeftClickConfirm;

    public boolean isEmptyBuyState() {
        return offerType.equals("buy") && currentItemId == -1;
    }
}
