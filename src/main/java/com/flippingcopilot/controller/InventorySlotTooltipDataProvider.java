package com.flippingcopilot.controller;

import com.flippingcopilot.model.*;
import com.flippingcopilot.rs.PortfolioStateRS;
import com.flippingcopilot.ui.UIUtilities;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.util.ColorUtil;

import javax.inject.*;
import java.text.NumberFormat;
import java.util.*;

@Singleton
@Slf4j
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class InventorySlotTooltipDataProvider {

    private final ItemManager itemManager;
    private final SuggestionManager suggestionManager;
    private final ItemController itemController;
    private final PortfolioStateRS portfolioStateRS;

    public InventorySlotTooltipData getTooltipData(int itemId, int quantity, TooltipHoverSource source) {
        if (!portfolioStateRS.get().isLoaded()) {
            return null;
        }
        int unnotedItemId = itemController.toUnnotedItemId(itemId);
        PortfolioItemCardData itemData = portfolioStateRS.get().getItemCardDataByItemId().get(unnotedItemId);
        if (itemData == null) {
            return null;
        }

        String itemName = itemManager.getItemComposition(itemData.getItemId()).getName();
        Suggestion suggestion = suggestionManager.getSuggestion();
        Suggestion.PortfolioItem portfolioItem = findPortfolioItem(suggestion, itemData.getItemId());
        List<String> lines = buildTooltipLines(itemData, portfolioItem, source);
        return new InventorySlotTooltipData(itemData.getItemId(), quantity, itemName, lines);
    }

    List<String> buildTooltipLines(PortfolioItemCardData itemData, Suggestion.PortfolioItem portfolioItem, TooltipHoverSource source) {
        boolean inPortfolio = itemData.isInPortfolio();

        List<String> lines = new ArrayList<>(5);

        if (inPortfolio && itemData.getPlannedHoldMinutes() > 0) {
            String duration = UIUtilities.formatDurationMinutes(itemData.getPlannedHoldMinutes());
            lines.add(ColorUtil.wrapWithColorTag("Hold:", UIUtilities.BUY_PRICE_COLOR) + " "
                    + ColorUtil.wrapWithColorTag(duration, ColorScheme.GRAND_EXCHANGE_ALCH));
        }
        lines.add(formatQuantityLine(itemData.getRuneliteInventoryQuantity(), itemData.getSuggestionBankQuantity(), source));
        if (itemData.isPartiallyInPortfolio()) {
            lines.add(greyLabel("Quantity in Portfolio") + NumberFormat.getIntegerInstance().format(itemData.getPortfolioQuantity()));
        }
        if (inPortfolio) {
            lines.add(greyLabel("Time held") + UIUtilities.formatDurationMinutes(itemData.getHeldMinutes()));
            lines.add(greyLabel("Avg buy price") + (portfolioItem == null || portfolioItem.getAmount() <= 0
                    ? "Unknown"
                    : UIUtilities.formatProfit(portfolioItem.getUnitBuyPrice())));
        }
        Long totalValue = calculateValue(itemData);
        lines.add(greyLabel("Total value") + (totalValue == null ? "Unknown" : UIUtilities.formatProfit(totalValue)));
        if (inPortfolio) {
            Long unrealizedProfit = itemData.getUnrealizedUnitProfit() == null ? null : itemData.inventoryTooltipUnrealizedProfit();
            lines.add(greyLabel("Unrealized Profit") + UIUtilities.colorTooltipValue(unrealizedProfit == null ? "Unknown" : UIUtilities.formatProfit(unrealizedProfit)));
            String unrealizedRoi = calculateUnrealizedRoi(itemData, portfolioItem);
            lines.add(greyLabel("Unrealized ROI") + UIUtilities.colorTooltipValue(unrealizedRoi == null ? "Unknown" : unrealizedRoi));
        }
        return lines;
    }

    private String calculateUnrealizedRoi(PortfolioItemCardData itemData, Suggestion.PortfolioItem portfolioItem) {
        if (portfolioItem == null || portfolioItem.getAmount() <= 0 || portfolioItem.getUnitBuyPrice() <= 0 || itemData.getUnrealizedUnitProfit() == null) {
            return null;
        }
        double roi = (double) itemData.getUnrealizedUnitProfit() / (double) portfolioItem.getUnitBuyPrice();
        return String.format("%.2f%%", roi * 100.0d);
    }

    private Suggestion.PortfolioItem findPortfolioItem(Suggestion suggestion, int itemId) {
        if (suggestion == null || suggestion.getPortfolioItems() == null || suggestion.getPortfolioItems().isEmpty()) {
            return null;
        }
        for (Suggestion.PortfolioItem portfolioItem : suggestion.getPortfolioItems()) {
            if (portfolioItem != null && portfolioItem.getItemId() == itemId) {
                return portfolioItem;
            }
        }
        return null;
    }

    private Long calculateValue(PortfolioItemCardData itemData) {
        long unitPrice = itemData.getPostTaxSellUnitPrice();
        if (unitPrice <= 0) {
            return null;
        }
        long totalQuantity = Math.max(0L, (long) itemData.getRuneliteInventoryQuantity() + itemData.getSuggestionBankQuantity());
        return unitPrice * totalQuantity;
    }

    private String formatQuantityLine(int inventoryQuantity, long bankQuantity, TooltipHoverSource source) {
        NumberFormat fmt = NumberFormat.getIntegerInstance();
        String invPart = greyLabel("Inventory") + fmt.format(Math.max(0, inventoryQuantity));
        String bankPart = greyLabel("Bank") + fmt.format(Math.max(0L, bankQuantity));

        if (source == TooltipHoverSource.BANK) {
            if (inventoryQuantity <= 0) {
                return bankPart;
            }
            return bankPart + ", " + invPart;
        }
        if (bankQuantity <= 0) {
            return invPart;
        }
        return invPart + ", " + bankPart;
    }

    private static String greyLabel(String label) {
        return ColorUtil.wrapWithColorTag(label + ":", ColorScheme.TEXT_COLOR) + " ";
    }
}
