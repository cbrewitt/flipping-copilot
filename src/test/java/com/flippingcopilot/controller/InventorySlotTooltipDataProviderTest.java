package com.flippingcopilot.controller;

import com.flippingcopilot.model.PortfolioItemCardData;
import com.flippingcopilot.model.Suggestion;
import com.flippingcopilot.model.TooltipHoverSource;
import com.flippingcopilot.rs.OsrsLoginRS;
import com.flippingcopilot.rs.PortfolioStateRS;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.util.ColorUtil;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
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
        for (TooltipHoverSource source : TooltipHoverSource.values()) {
            List<String> lines = tooltips.buildTooltipLines(item, null, source);
            assertEquals("<col=ffffff>Hold for:</col> " + ColorUtil.wrapWithColorTag("1h 22m", ColorScheme.GRAND_EXCHANGE_ALCH),
                    lines.get(0));
            assertTrue(lines.contains("Time held: 12m"));
        }
    }

    @Test
    public void omitsHoldForOlderPayloadsClearedRecommendationsAndOutsideHoldings() throws IOException {
        for (PortfolioItemCardData item : List.of(decodeItem(true, null), decodeItem(true, 0), decodeItem(false, 82))) {
            List<String> lines = tooltips.buildTooltipLines(item, null, TooltipHoverSource.INVENTORY);
            assertFalse(lines.stream().anyMatch(line -> line.contains("Hold for:")));
        }
    }

    private PortfolioItemCardData decodeItem(boolean inPortfolio, Integer holdMinutes) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CodedOutputStream out = CodedOutputStream.newInstance(bytes);
        out.writeInt32(1, 561);
        out.writeInt32(inPortfolio ? 7 : 15, 2);
        out.writeInt32(10, 12);
        if (holdMinutes != null) {
            out.writeInt32(19, holdMinutes);
        }
        out.flush();
        Suggestion.PortfolioItem item = Suggestion.PortfolioItem.decodeProto(CodedInputStream.newInstance(bytes.toByteArray()));
        return portfolio.buildPortfolioState(Map.of(561, 1), Map.of(561, 1), List.of(item), null, null)
                .getItemCardDataByItemId().get(561);
    }
}
