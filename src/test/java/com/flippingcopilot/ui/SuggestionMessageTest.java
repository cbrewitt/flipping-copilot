package com.flippingcopilot.ui;

import com.flippingcopilot.model.DumpAlert;
import com.flippingcopilot.model.Suggestion;
import com.flippingcopilot.ui.components.AccountDropdown;
import com.flippingcopilot.ui.flipsdialog.PaginatedTablePanel;
import com.flippingcopilot.util.ProtoUtils;
import org.junit.Test;

import javax.swing.*;
import javax.swing.plaf.basic.BasicHTML;
import java.text.NumberFormat;
import java.util.Base64;
import java.util.Collections;

import static org.junit.Assert.*;

public class SuggestionMessageTest {
    @Test
    public void rendersDumpFrameFromGoEncoder() throws Exception {
        // Encoded by apigen.DumpAlert.Encode in coflip-server with a styled alert and a literal item name.
        byte[] frame = Base64.getDecoder().decode("CioYAVoMRHVtcCBhbGVydCEhcAF6DEEgJiBCIDxyYXJlPqABy5Tp/w+oAQE=");
        Suggestion suggestion = DumpAlert.decodeProto(frame).suggestion;
        assertTrue(suggestion.isBuyDumpSuggestion());
        assertEquals("<font color='#FA4A4B'><b>Dump alert!!</b></font>", SuggestionPanel.formatSuggestionMessage(suggestion));
        assertEquals("A & B <rare>", suggestion.getName());
        assertTrue(SuggestionPanel.quantityNameAndPrice(suggestion, NumberFormat.getInstance())
                .contains("<FONT COLOR=white>A &amp; B &lt;rare&gt;</FONT>"));
    }

    @Test
    public void decodesColourAndBoldAndEscapesOnlyTheText() {
        Suggestion suggestion = Suggestion.decodeProto(ProtoUtils.encodeMessage(out -> {
            out.writeString(11, "<i>Dump alert!!</i> & more");
            out.writeUInt32(20, 0xFFFA4A4B);
            out.writeBool(21, true);
        }));
        assertEquals("<font color='#FA4A4B'><b>&lt;i&gt;Dump alert!!&lt;/i&gt; &amp; more</b></font>",
                SuggestionPanel.formatSuggestionMessage(suggestion));
    }

    @Test
    public void explicitBlackIsDifferentFromDefaultAndOldMarkupIsLiteral() {
        Suggestion black = Suggestion.decodeProto(ProtoUtils.encodeMessage(out -> {
            out.writeString(11, "Black");
            out.writeUInt32(20, 0xFF000000);
        }));
        assertEquals("<font color='#000000'>Black</font>", SuggestionPanel.formatSuggestionMessage(black));
        Suggestion legacy = Suggestion.decodeProto(ProtoUtils.encodeMessage(out ->
                out.writeString(11, "<FONT COLOR=red>Warning</FONT>")));
        assertEquals("&lt;FONT COLOR=red&gt;Warning&lt;/FONT&gt;", SuggestionPanel.formatSuggestionMessage(legacy));
        assertEquals("", SuggestionPanel.formatSuggestionMessage(new Suggestion()));
    }

    @Test
    public void onlyTheLocalManageLinkIsMarkupInAnError() {
        String error = SuggestionPanel.formatSuggestionError("Account limit <b>reached</b> & <manage>");
        assertEquals("Error: Account limit &lt;b&gt;reached&lt;/b&gt; &amp; "
                + "<a href='#' style='text-decoration:underline'>manage</a>", error);
        assertEquals("Error: &amp;lt;manage&amp;gt;", SuggestionPanel.formatSuggestionError("&lt;manage&gt;"));
    }

    @Test
    public void namesRemainPlainTextInLabelsDropdownsAndTables() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String name = "<html><b>Player</b></html>";
            assertPlain(UIUtilities.plainLabel(name), name);
            AccountDropdown dropdown = new AccountDropdown(() -> Collections.singletonMap(name, 42), id -> {}, name);
            dropdown.refresh();
            assertPlain((JLabel) dropdown.getRenderer().getListCellRendererComponent(
                    new JList<>(), name, 0, false, false), name);
            assertEquals(Integer.valueOf(42), dropdown.getSelectedAccountId());

            PaginatedTablePanel<String> panel = new PaginatedTablePanel<>(
                    new String[]{"Account", "Item"}, value -> new Object[]{value, value});
            panel.centerColumns(1);
            JTable table = panel.table();
            for (int i = 0; i < 2; i++) {
                assertPlain((JLabel) table.getCellRenderer(0, i).getTableCellRendererComponent(
                        table, name, false, false, 0, i), name);
            }
        });
    }

    private static void assertPlain(JLabel label, String name) {
        assertEquals(name, label.getText());
        assertNull(label.getClientProperty(BasicHTML.propertyKey));
    }
}
