package com.flippingcopilot.ui;

import com.flippingcopilot.model.Offer;
import com.flippingcopilot.model.OfferStatus;
import com.flippingcopilot.model.Suggestion;
import com.flippingcopilot.model.SuggestionManager;
import com.flippingcopilot.util.ProfitCalculator;
import lombok.RequiredArgsConstructor;
import net.runelite.api.*;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.overlay.*;
import net.runelite.client.ui.overlay.tooltip.*;

import javax.inject.*;
import java.awt.Dimension;
import java.awt.Graphics2D;

@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class GeOfferTooltipOverlay extends Overlay {
    private final Client client;
    private final ProfitCalculator profitCalculator;
    private final TooltipManager tooltipManager;
    private final SuggestionManager suggestionManager;

    {
        setPosition(OverlayPosition.DYNAMIC);
        setLayer(OverlayLayer.ABOVE_WIDGETS);
        setPriority(OverlayPriority.LOW);
    }

    @Override
    public Dimension render(Graphics2D graphics) {
        Widget overview = client.getWidget(InterfaceID.GeOffers.INDEX);
        if (overview == null || overview.isHidden() || client.isMenuOpen()) {
            return null;
        }

        for (MenuEntry entry : client.getMenu().getMenuEntries()) {
            int widgetId = entry.getParam1();
            if (widgetId < InterfaceID.GeOffers.INDEX_0 || widgetId > InterfaceID.GeOffers.INDEX_7) {
                continue;
            }
            int slot = widgetId - InterfaceID.GeOffers.INDEX_0;
            GrandExchangeOffer live = client.getGrandExchangeOffers()[slot];
            if (live == null) break;
            Offer offer = Offer.fromRunelite(live, slot);
            if (offer.getStatus() == OfferStatus.EMPTY) break;

            Suggestion.SlotEstimate estimate = suggestionManager.getSlotEstimates()[slot];
            Long profit;
            if (offer.getStatus() == OfferStatus.SELL) {
                profit = profitCalculator.calculateProfitPerItem(offer.getItemId(), offer.getPrice());
                if (profit != null) profit *= offer.getAmountTotal();
            } else {
                if (!offer.isActive() && offer.getAmountTraded() == 0) break;
                profit = estimate == null ? null : estimate.profit;
            }
            String text = "Profit: " + UIUtilities.colorTooltipValue(profit == null ? "Unknown" : UIUtilities.formatProfit(profit));
            if (offer.isActive()) {
                text += "<br>Estimated time: " + (estimate == null || estimate.duration == null
                        ? "Unknown" : UIUtilities.formatSuggestionDuration(estimate.duration));
            }
            tooltipManager.add(new Tooltip(text));
            break;
        }
        return null;
    }
}
