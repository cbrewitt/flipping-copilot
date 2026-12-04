package com.flippingcopilot.controller;

import net.runelite.api.gameval.InterfaceID;

import com.flippingcopilot.model.GEOfferScreenSetupOfferState;
import com.flippingcopilot.model.Suggestion;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.gameval.*;
import net.runelite.api.widgets.*;

import javax.inject.*;
import java.util.Arrays;

import static net.runelite.api.VarPlayer.CURRENT_GE_ITEM;
import static net.runelite.api.Varbits.GE_OFFER_CREATION_TYPE;

@Slf4j
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class GrandExchange {
    // GE offer-setup price varp (64-bit since the 2026-09-30 max-cash update; unnamed in RuneLite 1.13.1).
    static final int GE_SETUP_PRICE_VARP = 5753;

    private final Client client;

    private Suggestion submittedFor;
    private int submittedSlot;
    private final SubmittedAmount submittedPrice = new SubmittedAmount();
    private final SubmittedAmount submittedQuantity = new SubmittedAmount();

    static class SubmittedAmount {
        private long value = -1;
        private long previous;
        private int tick;

        void set(long amount, long live, int tick) {
            value = Math.max(0, amount);
            previous = live;
            this.tick = tick;
        }

        long resolve(long live, long expected, int now) {
            if (value < 0) return live;
            // An Enter just before a tick boundary can receive its GE update during the following tick.
            if (live == value || (value == expected && (live != previous || now - tick > 1))) {
                value = -1;
                return live;
            }
            return value;
        }
    }

    void clearSubmittedAmounts() {
        submittedFor = null;
        submittedPrice.value = submittedQuantity.value = -1;
    }

    private boolean trackSubmittedOffer(Suggestion suggestion) {
        int slot = getOpenSlot();
        if (slot < 0 || suggestion == null || client.getVarpValue(CURRENT_GE_ITEM) != suggestion.getItemId()
                || !getOfferType().equals(suggestion.offerType())) {
            clearSubmittedAmounts();
            return false;
        }
        if (submittedFor != suggestion || submittedSlot != slot) {
            clearSubmittedAmounts();
            submittedFor = suggestion;
            submittedSlot = slot;
        }
        return true;
    }

    void recordSubmission(Suggestion suggestion, boolean price, long amount) {
        if (!trackSubmittedOffer(suggestion)) return;
        int tick = client.getTickCount();
        if (price) submittedPrice.set(amount, getOfferPrice(), tick);
        else submittedQuantity.set(amount <= Integer.MAX_VALUE ? amount : 0, getOfferQuantity(), tick);
    }

    boolean isHomeScreenOpen() {
        return isOpen() && !isSlotOpen();
    }

    boolean isSlotOpen() {
        return getOpenSlot() != -1;
    }

    String getOfferType() {
        return client.getVarbitValue(GE_OFFER_CREATION_TYPE) == 1 ? "sell" : "buy";
    }

    boolean isCollectButtonVisible() {
        Widget w = client.getWidget(InterfaceID.GE_OFFERS, 6);
        if (w == null) {
            return false;
        }
        Widget[] children = w.getChildren();
        if(children == null) {
            return false;
        }
        return Arrays.stream(children).anyMatch(c -> !c.isHidden() && "Collect".equals(c.getText()));
    }

    int getOpenSlot() {
        return client.getVarbitValue(VarbitID.GE_SELECTEDSLOT) - 1;
    }

    Widget getSlotWidget(int slot) {
        return client.getWidget(InterfaceID.GE_OFFERS, 7 + slot);
    }

    Widget getBuyButton(int slot) {
        Widget slotWidget = getSlotWidget(slot);
        if (slotWidget == null) {
            return null;
        }
        return slotWidget.getChild(0);
    }

    Widget getCollectButton() {
        Widget topBar = client.getWidget(InterfaceID.GE_OFFERS, 6);
        if (topBar == null) {
            return null;
        }
        return topBar.getChild(2);
    }

    Widget getOfferContainerWidget() {
        return client.getWidget(InterfaceID.GE_OFFERS, 26);
    }

    Widget getConfirmButton() {
        Widget offerContainer = getOfferContainerWidget();
        if (offerContainer == null) {
            return null;
        }
        return offerContainer.getChild(58);
    }

    int getOfferQuantity() {
        return client.getVarbitValue(VarbitID.GE_NEWOFFER_QUANTITY);
    }

    long getOfferPrice() {
        return client.getVarpLongValue(GE_SETUP_PRICE_VARP);
    }

    boolean isOfferTypeSell() {
        return client.getVarbitValue(VarbitID.GE_NEWOFFER_TYPE) == 1;
    }

    public boolean isOpen() {
        return client.getWidget(InterfaceID.GE_OFFERS, 7) != null;
    }

    public boolean isPreviousSearchSet() {
        return client.getVarpValue(VarPlayerID.GE_LAST_SEARCHED) != -1;
    }

    public boolean showLastSearchEnabled() {
        return client.getVarbitValue(VarbitID.DISABLE_LAST_SEARCHED) == 0;
    }

    public Widget getSetQuantityButton() {
        Widget offerContainer = getOfferContainerWidget();
        if (offerContainer == null) {
            return null;
        }
        return offerContainer.getChild(51);
    }

    public Widget getSetPriceButton() {
        Widget offerContainer = getOfferContainerWidget();
        if (offerContainer == null) {
            return null;
        }
        return offerContainer.getChild(54);
    }

    public Widget getSetQuantityAllButton() {
        Widget offerContainer = getOfferContainerWidget();
        if (offerContainer == null) {
            return null;
        }
        return offerContainer.getChild(50);
    }

    GEOfferScreenSetupOfferState getOfferScreenSetupOfferState(Suggestion suggestion) {
        if (!isSlotOpen() || !isSetupOfferOpen()) return null;
        long price = getOfferPrice();
        int quantity = getOfferQuantity();
        if (submittedFor != null && trackSubmittedOffer(suggestion)) {
            int tick = client.getTickCount();
            price = submittedPrice.resolve(price, suggestion.getPrice(), tick);
            quantity = (int) submittedQuantity.resolve(quantity, suggestion.getQuantity(), tick);
        }
        return new GEOfferScreenSetupOfferState(getOfferType(), client.getVarpValue(CURRENT_GE_ITEM),
                price, quantity, isSearchOpen());
    }

    Widget getBackButton() {
        return client.getWidget(InterfaceID.GE_OFFERS, 4);
    }

    public boolean isSetupOfferOpen() {
        Widget confirmButton = getConfirmButton();
        return confirmButton != null && !confirmButton.isHidden();
    }

    private boolean isSearchOpen() {
        Widget searchResults = client.getWidget(ComponentID.CHATBOX_GE_SEARCH_RESULTS);
        return searchResults != null && !searchResults.isHidden();
    }
}
