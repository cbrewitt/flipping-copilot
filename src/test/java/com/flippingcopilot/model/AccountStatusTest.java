package com.flippingcopilot.model;

import com.google.gson.Gson;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.WireFormat;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;

import static org.junit.Assert.*;

public class AccountStatusTest {
    private static final int ITEM_ID = 4151;

    @Test
    public void testMoreGpNeeded() {
        AccountStatus accountStatus = new AccountStatus();
        assert accountStatus.moreGpNeeded();
    }

    @Test
    public void testNoMoreGpNeeded() {
        AccountStatus accountStatus = new AccountStatus();
        accountStatus.getInventory().add(new RSItem(995, 2000));
        assert !accountStatus.moreGpNeeded();
    }

    @Test
    public void testBuyAndHoldModeDefaultsToTrue() {
        AccountStatus accountStatus = new AccountStatus();
        assert accountStatus.isBuyAndHold();
    }

    @Test
    public void testHasSufficientInventoryForSellSuggestionRequiresInventoryQuantity() {
        AccountStatus accountStatus = new AccountStatus();
        accountStatus.getInventory().add(new RSItem(ITEM_ID, 3));
        accountStatus.setBankAvailable(true);
        accountStatus.setBankInventory(Collections.singletonMap(ITEM_ID, 10));
        Suggestion suggestion = sellSuggestion(5);

        assert !accountStatus.hasSufficientInventoryForSellSuggestion(suggestion);
        assert !accountStatus.isCollectNeeded(suggestion, false);
    }

    @Test
    public void testHasSufficientInventoryForSellSuggestionWhenInventoryQuantityMatches() {
        AccountStatus accountStatus = new AccountStatus();
        accountStatus.getInventory().add(new RSItem(ITEM_ID, 5));
        Suggestion suggestion = sellSuggestion(5);

        assert accountStatus.hasSufficientInventoryForSellSuggestion(suggestion);
    }

    @Test
    public void testEncodeProtoIncludesBuyAndHoldAtField30() {
        AccountStatus accountStatus = new AccountStatus();
        accountStatus.setUncollected(Collections.emptyMap());

        byte[] payload = accountStatus.encodeProto(false);

        assert contains(payload, new byte[]{(byte) 0xF0, 0x01, 0x01});
        assert !contains(payload, new byte[]{(byte) 0xE8, 0x01, 0x01});
    }

    @Test
    public void sellFromBankDefaultsOnForNewAndExistingAccounts() {
        assertTrue(new AccountSuggestionPreferences().isSellFromBank());
        Gson gson = new Gson();
        assertTrue(gson.fromJson("{\"buyAndHold\":false}", AccountSuggestionPreferences.class).isSellFromBank());
        AccountSuggestionPreferences prefs = new AccountSuggestionPreferences();
        prefs.setSellFromBank(false);
        assertFalse(gson.fromJson(gson.toJson(prefs), AccountSuggestionPreferences.class).isSellFromBank());
    }

    @Test
    public void sellFromBankSendsExplicitOnAndOff() throws IOException {
        AccountStatus status = new AccountStatus();
        status.setUncollected(Collections.emptyMap());
        status.setBuyAndHold(false);
        assertEquals(Boolean.TRUE, readBool(status, 36));
        status.setSellFromBank(false);
        assertEquals(Boolean.FALSE, readBool(status, 36));
    }

    @Test
    public void sendsGeWindowAndLocationIndependently() throws IOException {
        AccountStatus status = new AccountStatus();
        status.setUncollected(Collections.emptyMap());
        status.setAtGe(true);
        assertEquals(Boolean.FALSE, readBool(status, 37));
        assertEquals(Boolean.TRUE, readBool(status, 38));
        status.setGeOpen(true);
        status.setAtGe(false);
        assertEquals(Boolean.TRUE, readBool(status, 37));
        assertEquals(Boolean.FALSE, readBool(status, 38));
    }

    @Test
    public void sendsAccountHashOnlyWhenLoggedIn() throws IOException {
        AccountStatus status = new AccountStatus();
        status.setUncollected(Collections.emptyMap());
        assertNull(readSFixed64(status, 39));
        status.setAccountHash(-6148914691236517206L);
        assertEquals(Long.valueOf(-6148914691236517206L), readSFixed64(status, 39));
    }

    private static Long readSFixed64(AccountStatus status, int field) throws IOException {
        CodedInputStream input = CodedInputStream.newInstance(status.encodeProto(false));
        for (int tag = input.readTag(); tag != 0; tag = input.readTag()) {
            if (WireFormat.getTagFieldNumber(tag) == field) {
                assertEquals(WireFormat.WIRETYPE_FIXED64, WireFormat.getTagWireType(tag));
                return input.readSFixed64();
            }
            input.skipField(tag);
        }
        return null;
    }

    private static Boolean readBool(AccountStatus status, int field) throws IOException {
        CodedInputStream input = CodedInputStream.newInstance(status.encodeProto(false));
        for (int tag = input.readTag(); tag != 0; tag = input.readTag()) {
            if (WireFormat.getTagFieldNumber(tag) == field) {
                return input.readBool();
            }
            input.skipField(tag);
        }
        return null;
    }

    @Test
    public void disablingBankSellingPromptsCollectionForMissingUnits() {
        AccountStatus status = new AccountStatus();
        status.getInventory().add(new RSItem(ITEM_ID, 3));
        status.setUncollected(Collections.singletonMap(ITEM_ID, 2L));
        status.setBankAvailable(true);
        status.setBankInventory(Collections.singletonMap(ITEM_ID, 20));
        Suggestion suggestion = sellSuggestion(5);
        assertTrue(status.shouldSellFromBank(suggestion));

        status.setSellFromBank(false);
        assertFalse(status.shouldSellFromBank(suggestion));
        assertTrue(status.isCollectNeeded(suggestion, false));

        status.setBankAvailable(false);
        suggestion.setBankItems(Collections.singletonMap(ITEM_ID, 20));
        assertFalse(status.shouldSellFromBank(suggestion));
        assertTrue(status.isCollectNeeded(suggestion, false));
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static Suggestion sellSuggestion(int quantity) {
        Suggestion suggestion = new Suggestion();
        suggestion.setType(SuggestionType.SELL);
        suggestion.setItemId(ITEM_ID);
        suggestion.setQuantity(quantity);
        return suggestion;
    }
}
