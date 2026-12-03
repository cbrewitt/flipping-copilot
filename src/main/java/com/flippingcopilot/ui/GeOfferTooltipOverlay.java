package com.flippingcopilot.ui;

import com.flippingcopilot.config.FlippingCopilotConfig;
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
import java.util.Locale;

@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class GeOfferTooltipOverlay extends Overlay {
    private final Client client;
    private final ProfitCalculator profitCalculator;
    private final TooltipManager tooltipManager;
    private final FlippingCopilotConfig config;

    {
        setPosition(OverlayPosition.DYNAMIC);
        setLayer(OverlayLayer.ABOVE_WIDGETS);
        setPriority(OverlayPriority.LOW);
    }

    @Override
    public Dimension render(Graphics2D graphics) {
        if (!config.offerTooltips()) return null;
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
            GrandExchangeOffer offer = client.getGrandExchangeOffers()[slot];
            if (offer == null || offer.getState() != GrandExchangeOfferState.SELLING) break;

            Long unitCost = profitCalculator.portfolioUnitBuyPrice(offer.getItemId());
            Long profit = profitCalculator.calculateProfitPerItem(offer.getItemId(), offer.getPrice(), unitCost);
            long cost = unitCost == null ? 0 : unitCost * offer.getTotalQuantity();
            if (profit == null || cost <= 0) break;
            profit *= offer.getTotalQuantity();
            String roi = String.format(Locale.ENGLISH, "%.2f%%", 100.0 * profit / cost);
            String text = "Profit: " + UIUtilities.colorTooltipValue(UIUtilities.formatProfit(profit));
            text += "<br>ROI: " + UIUtilities.colorTooltipValue(roi);
            tooltipManager.add(new Tooltip(text));
            break;
        }
        return null;
    }
}
