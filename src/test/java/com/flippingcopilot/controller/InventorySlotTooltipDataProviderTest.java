package com.flippingcopilot.controller;

import com.flippingcopilot.model.PortfolioItemCardData;
import com.flippingcopilot.model.Suggestion;
import com.flippingcopilot.model.TooltipHoverSource;
import com.flippingcopilot.rs.OsrsLoginRS;
import com.flippingcopilot.rs.PortfolioStateRS;
import com.flippingcopilot.util.ProtoUtils;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.util.ColorUtil;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class InventorySlotTooltipDataProviderTest {
    private final ItemController items = new ItemController(null, null, null, null, new DoesNothingExecutorService());
    private final PortfolioStateRS portfolio = new PortfolioStateRS(new OsrsLoginRS(), items, null, null, null);
    private final InventorySlotTooltipDataProvider tooltips = new InventorySlotTooltipDataProvider(null, null, items, portfolio);

    @Test
    public void showsRemainingHoldFirstWithSessionTimeColorInInventoryAndBank() throws IOException {
        PortfolioItemCardData item = decodeItem(true, 82);
        Suggestion.PortfolioItem holding = new Suggestion.PortfolioItem();
        holding.setPortfolioAmount(2);
        holding.setPortfolioBuySpend(150);
        for (TooltipHoverSource source : TooltipHoverSource.values()) {
            List<String> lines = tooltips.buildTooltipLines(item, holding, source);
            assertEquals("<col=32a0fa>Hold:</col> " + ColorUtil.wrapWithColorTag("1h 22m", ColorScheme.GRAND_EXCHANGE_ALCH),
                    lines.get(0));
            String inventory = "Inventory: <col=c6c6c6>1</col>";
            String bank = "Bank: <col=c6c6c6>1</col>";
            assertEquals(source == TooltipHoverSource.BANK ? bank + ", " + inventory : inventory + ", " + bank, lines.get(1));
            assertTrue(lines.contains("Time held: <col=c6c6c6>12m</col>"));
            assertTrue(lines.contains("Avg buy price: <col=c6c6c6>75 gp</col>"));
            assertTrue(lines.contains("Total value: <col=c6c6c6>200 gp</col>"));
        }
    }

    @Test
    public void roundsHoldTimesOverOneDayToTheNearestDay() throws IOException {
        Map<Integer, String> durations = Map.of(
                24 * 60 - 1, "23h 59m",
                24 * 60, "1d",
                36 * 60 - 1, "1d",
                36 * 60, "2d",
                60 * 60, "3d");
        for (Map.Entry<Integer, String> duration : durations.entrySet()) {
            PortfolioItemCardData item = decodeItem(true, duration.getKey());
            String expected = "<col=32a0fa>Hold:</col> " + ColorUtil.wrapWithColorTag(duration.getValue(), ColorScheme.GRAND_EXCHANGE_ALCH);
            assertEquals(expected, tooltips.buildTooltipLines(item, null, TooltipHoverSource.INVENTORY).get(0));
        }
    }

    @Test
    public void omitsHoldForOlderPayloadsClearedRecommendationsAndOutsideHoldings() throws IOException {
        for (PortfolioItemCardData item : List.of(decodeItem(true, null), decodeItem(true, 0), decodeItem(false, 82))) {
            List<String> lines = tooltips.buildTooltipLines(item, null, TooltipHoverSource.INVENTORY);
            assertFalse(lines.stream().anyMatch(line -> line.contains("Hold:")));
        }
    }

    private PortfolioItemCardData decodeItem(boolean inPortfolio, Integer holdMinutes) throws IOException {
        return decodeItem(inPortfolio, holdMinutes, 0, null);
    }

    @Test
    public void showsExactSellPriceFirstForFreshPortfolioItemsWithoutAHold() throws IOException {
        Instant future = Instant.now().plusSeconds(3600);
        long price = 3_000_123_456L;
        PortfolioItemCardData sell = decodeItem(true, 0, price, future);
        for (TooltipHoverSource source : TooltipHoverSource.values()) {
            List<String> lines = tooltips.buildTooltipLines(sell, null, source);
            assertEquals("<col=ff9040>Sell:</col> " + ColorUtil.wrapWithColorTag("3,000,123,456 gp", ColorScheme.GRAND_EXCHANGE_ALCH),
                    lines.get(0));
        }
        for (PortfolioItemCardData item : List.of(
                decodeItem(true, 82, price, future),
                decodeItem(false, 0, price, future),
                decodeItem(true, 0, price, Instant.EPOCH),
                decodeItem(true, 0, price, null),
                decodeItem(true, 0, 0, future),
                decodeItem(true, null))) {
            List<String> lines = tooltips.buildTooltipLines(item, null, TooltipHoverSource.INVENTORY);
            assertFalse(lines.stream().anyMatch(line -> line.contains("Sell:")));
        }
    }

    private PortfolioItemCardData decodeItem(boolean inPortfolio, Integer holdMinutes, long sellPrice,
                                             Instant validUntil) throws IOException {
        return decodeItem(inPortfolio, holdMinutes, sellPrice, validUntil, 150);
    }

    @Test
    public void sellPriceStaysGoldForLossAndBreakEven() throws IOException {
        Instant future = Instant.now().plusSeconds(3600);
        // Two items return 200 gp after tax, even though the listing price is 102 gp each.
        PortfolioItemCardData loss = decodeItem(true, 0, 102, future, 202);
        PortfolioItemCardData breakEven = decodeItem(true, 0, 102, future, 200);
        String expected = "<col=ff9040>Sell:</col> " + ColorUtil.wrapWithColorTag("102 gp", ColorScheme.GRAND_EXCHANGE_ALCH);
        for (TooltipHoverSource source : TooltipHoverSource.values()) {
            assertEquals(expected,
                    tooltips.buildTooltipLines(loss, null, source).get(0));
            assertEquals(expected,
                    tooltips.buildTooltipLines(breakEven, null, source).get(0));
        }
    }

    private PortfolioItemCardData decodeItem(boolean inPortfolio, Integer holdMinutes, long sellPrice,
                                            Instant validUntil, long buySpend) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CodedOutputStream out = CodedOutputStream.newInstance(bytes);
        out.writeInt32(1, 561);
        out.writeInt32(inPortfolio ? 7 : 15, 2);
        out.writeInt64(inPortfolio ? 8 : 16, 200);
        out.writeInt64(inPortfolio ? 9 : 17, buySpend);
        out.writeInt32(10, 12);
        if (holdMinutes != null) {
            out.writeInt32(19, holdMinutes);
        }
        if (sellPrice != 0) {
            out.writeInt64(20, sellPrice);
        }
        if (validUntil != null) {
            out.writeByteArray(21, ProtoUtils.encodeMessage(ts -> ts.writeInt64(1, validUntil.getEpochSecond())));
        }
        out.flush();
        Suggestion.PortfolioItem item = Suggestion.PortfolioItem.decodeProto(CodedInputStream.newInstance(bytes.toByteArray()));
        return portfolio.buildPortfolioState(Map.of(561, 1), Map.of(561, 1), List.of(item), null, null)
                .getItemCardDataByItemId().get(561);
    }
}
