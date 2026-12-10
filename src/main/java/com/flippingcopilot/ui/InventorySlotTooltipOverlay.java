package com.flippingcopilot.ui;

import net.runelite.api.Point;

import com.flippingcopilot.config.FlippingCopilotConfig;
import com.flippingcopilot.controller.*;
import com.flippingcopilot.model.*;
import lombok.RequiredArgsConstructor;
import net.runelite.api.*;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.overlay.*;
import net.runelite.client.ui.overlay.tooltip.*;

import javax.inject.*;
import java.awt.*;
import java.util.*;
import java.util.List;

@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class InventorySlotTooltipOverlay extends Overlay {

    private static final int INVENTORY_WIDGET_GROUP = 149;
    private static final int INVENTORY_WIDGET_CHILD = 0;
    private static final int GE_INVENTORY_WIDGET_GROUP = 467;
    private static final int GE_INVENTORY_WIDGET_CHILD = 0;
    private static final int BANK_WIDGET_GROUP = 12;
    private static final int[] BANK_ITEM_CONTAINER_CHILDREN = {12, 13, 89};
    private static final int BANK_INVENTORY_WIDGET_GROUP = 15;
    private static final int BANK_INVENTORY_WIDGET_CHILD = 3;

    private final Client client;
    private final InventorySlotTooltipDataProvider tooltipDataProvider;
    private final TooltipManager tooltipManager;
    private final PlayerLocationController playerLocationController;
    private final FlippingCopilotConfig config;

    {
        setPosition(OverlayPosition.DYNAMIC);
        setLayer(OverlayLayer.ABOVE_WIDGETS);
        setPriority(OverlayPriority.LOW);
    }

    @Override
    public Dimension render(Graphics2D graphics) {
        if (!config.portfolioTooltips()) {
            return null;
        }
        if (!playerLocationController.isNearGE()) {
            return null;
        }

        InventorySlotTooltipData tooltipData = findHoveredSlotTooltipData();
        if (tooltipData == null) {
            return null;
        }

        List<String> lines = tooltipData.getLines();
        if (lines != null && !lines.isEmpty()) {
            tooltipManager.add(new Tooltip(String.join("<br>", lines)));
        }
        return null;
    }

    private InventorySlotTooltipData findHoveredSlotTooltipData() {
        Point mousePos = client.getMouseCanvasPosition();
        if (mousePos == null) {
            return null;
        }

        for (SourcedWidget sourcedWidget : getVisibleItemWidgets()) {
            Widget[] children = sourcedWidget.widget.getDynamicChildren();
            if (children == null) {
                continue;
            }

            for (Widget child : children) {
                if (child == null || child.isHidden()) {
                    continue;
                }

                int itemId = child.getItemId();
                int quantity = child.getItemQuantity();
                if (itemId <= 0 || quantity <= 0) {
                    continue;
                }

                Rectangle bounds = child.getBounds();
                if (bounds == null || !bounds.contains(mousePos.getX(), mousePos.getY())) {
                    continue;
                }

                return tooltipDataProvider.getTooltipData(itemId, quantity, sourcedWidget.source);
            }
        }

        return null;
    }

    private List<SourcedWidget> getVisibleItemWidgets() {
        List<SourcedWidget> widgets = new ArrayList<>(3);
        Widget geInventory = client.getWidget(GE_INVENTORY_WIDGET_GROUP, GE_INVENTORY_WIDGET_CHILD);
        if (geInventory != null && !geInventory.isHidden()) {
            widgets.add(new SourcedWidget(geInventory, TooltipHoverSource.INVENTORY));
        }

        Widget inventory = client.getWidget(INVENTORY_WIDGET_GROUP, INVENTORY_WIDGET_CHILD);
        if (inventory != null && !inventory.isHidden()) {
            widgets.add(new SourcedWidget(inventory, TooltipHoverSource.INVENTORY));
        }

        for (int childId : BANK_ITEM_CONTAINER_CHILDREN) {
            Widget bankItems = client.getWidget(BANK_WIDGET_GROUP, childId);
            if (bankItems != null && !bankItems.isHidden()) {
                widgets.add(new SourcedWidget(bankItems, TooltipHoverSource.BANK));
            }
        }

        Widget bankInventory = client.getWidget(BANK_INVENTORY_WIDGET_GROUP, BANK_INVENTORY_WIDGET_CHILD);
        if (bankInventory != null && !bankInventory.isHidden()) {
            widgets.add(new SourcedWidget(bankInventory, TooltipHoverSource.INVENTORY));
        }

        return widgets;
    }

    @RequiredArgsConstructor
    private static class SourcedWidget {
        private final Widget widget;
        private final TooltipHoverSource source;
    }
}
