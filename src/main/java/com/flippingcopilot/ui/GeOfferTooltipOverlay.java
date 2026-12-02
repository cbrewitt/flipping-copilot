package com.flippingcopilot.ui;

import com.flippingcopilot.model.OfferStatus;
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
            GrandExchangeOffer offer = client.getGrandExchangeOffers()[widgetId - InterfaceID.GeOffers.INDEX_0];
            if (offer != null && OfferStatus.fromRunelite(offer.getState()) == OfferStatus.SELL) {
                Long unitProfit = profitCalculator.calculateProfitPerItem(offer.getItemId(), offer.getPrice());
                String profit = unitProfit == null ? "Unknown" : UIUtilities.formatProfit(unitProfit * offer.getTotalQuantity());
                tooltipManager.add(new Tooltip("Profit: " + UIUtilities.colorTooltipValue(profit)));
            }
            break;
        }
        return null;
    }
}
