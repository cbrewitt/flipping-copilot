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
import java.awt.Color;
import java.text.NumberFormat;
import java.util.*;

@Singleton
@Slf4j
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class InventorySlotTooltipDataProvider {

    private static final Color ITEM_NAME_COLOR = new Color(0xFF9040);
    private static final int MINUTES_PER_DAY = 24 * 60;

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

        int holdMinutes = itemData.getPlannedHoldMinutes();
        if (inPortfolio && holdMinutes > 0) {
            String duration = holdMinutes > MINUTES_PER_DAY
                    ? Math.round((double) holdMinutes / MINUTES_PER_DAY) + "d"
                    : UIUtilities.formatDurationMinutes(holdMinutes);
            lines.add(formatRecommendation("Hold:", UIUtilities.BUY_PRICE_COLOR, duration));
        } else if (inPortfolio && itemData.hasFreshSellPrice()) {
            String price = NumberFormat.getIntegerInstance(Locale.ENGLISH).format(itemData.getSellUnitPrice()) + " gp";
            lines.add(formatRecommendation("Sell:", ITEM_NAME_COLOR, price));
        }
        lines.add(formatQuantityLine(itemData.getRuneliteInventoryQuantity(), itemData.getSuggestionBankQuantity(), source));
        if (itemData.isPartiallyInPortfolio()) {
            lines.add("Quantity in Portfolio: " + NumberFormat.getIntegerInstance().format(itemData.getPortfolioQuantity()));
        }
        if (inPortfolio) {
            lines.add("Time held: " + greyValue(UIUtilities.formatDurationMinutes(itemData.getHeldMinutes())));
            lines.add("Avg buy price: " + greyValue(portfolioItem == null || portfolioItem.getAmount() <= 0
                    ? "Unknown"
                    : UIUtilities.formatProfit(portfolioItem.getUnitBuyPrice())));
        }
        Long totalValue = calculateValue(itemData);
        lines.add("Total value: " + greyValue(totalValue == null ? "Unknown" : UIUtilities.formatProfit(totalValue)));
        if (inPortfolio) {
            Long unrealizedProfit = itemData.getUnrealizedUnitProfit() == null ? null : itemData.inventoryTooltipUnrealizedProfit();
            lines.add("Unrealized Profit: " + (unrealizedProfit == null ? "Unknown" : UIUtilities.formatProfit(unrealizedProfit)));
            String unrealizedRoi = calculateUnrealizedRoi(itemData, portfolioItem);
            lines.add("Unrealized ROI: " + (unrealizedRoi == null ? "Unknown" : unrealizedRoi));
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
        String invPart = "Inventory: " + greyValue(fmt.format(Math.max(0, inventoryQuantity)));
        String bankPart = "Bank: " + greyValue(fmt.format(Math.max(0L, bankQuantity)));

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

    private static String formatRecommendation(String label, Color labelColor, String value) {
        return ColorUtil.wrapWithColorTag(label, labelColor) + " "
                + ColorUtil.wrapWithColorTag(value, ColorScheme.GRAND_EXCHANGE_ALCH);
    }

    private static String greyValue(String value) {
        return ColorUtil.wrapWithColorTag(value, ColorScheme.TEXT_COLOR);
    }
}
