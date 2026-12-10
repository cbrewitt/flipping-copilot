package com.flippingcopilot.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class UIUtilitiesTest {
    @Test
    public void quantityFormatterSupportsFullLongRange() {
        assertEquals("9,223,372.037T", UIUtilities.quantityToRSDecimalStack(Long.MAX_VALUE, true));
        assertEquals("-9,223,372.037T", UIUtilities.quantityToRSDecimalStack(Long.MIN_VALUE, true));
        assertEquals("1,000T", UIUtilities.quantityToRSDecimalStack(1_000_000_000_000_000L, false));
        assertEquals("1.5B", UIUtilities.quantityToRSDecimalStack(1_500_000_000L, true));
        assertEquals("0", UIUtilities.quantityToRSDecimalStack(0, false));
    }

    @Test
    public void truncateString_returnsOriginalString_whenLengthIsGreaterThanStringLength() {
        String result = UIUtilities.truncateString("Hello", 10);
        assertEquals("Hello", result);
    }

    @Test
    public void truncateString_returnsTruncatedString_whenLengthIsLessThanStringLength() {
        String result = UIUtilities.truncateString("Hello, World!", 5);
        assertEquals("Hello...", result);
    }

    @Test
    public void truncateString_returnsOriginalString_whenLengthIsEqualToStringLength() {
        String result = UIUtilities.truncateString("Hello", 5);
        assertEquals("Hello", result);
    }

    @Test
    public void truncateString_returnsEmptyString_whenInputStringIsEmpty() {
        String result = UIUtilities.truncateString("", 5);
        assertEquals("", result);
    }

    @Test
    public void truncateString_returnsTruncatedString_whenLengthIsZero() {
        String result = UIUtilities.truncateString("Hello, World!", 0);
        assertEquals("...", result);
    }

    @Test
    public void quantityToRSDecimalStack_largeNegativeValue_includesMinusSign() {
        String result = UIUtilities.quantityToRSDecimalStack(-15000, false);
        assertEquals("-15K", result);
    }

    @Test
    public void quantityToRSDecimalStack_smallNegativeValue_includesMinusSign() {
        String result = UIUtilities.quantityToRSDecimalStack(-406, false);
        assertEquals("-406", result);
    }

    @Test
    public void formatSuggestionDuration_roundsToNearestFiveMinutes_underAnHour() {
        String result = UIUtilities.formatSuggestionDuration(33 * 60);
        assertEquals("35min", result);
    }

    @Test
    public void formatSuggestionDuration_showsHoursAndMinutes_underOneDay() {
        String result = UIUtilities.formatSuggestionDuration((2 * 60 + 7) * 60);
        assertEquals("2h 5m", result);
    }

    @Test
    public void holdSuggestionRoundsLongDurationsBeforeFiveMinuteRounding() {
        assertEquals("35min", UIUtilities.formatSuggestionDuration(33 * 60, true));
        assertEquals("1d", UIUtilities.formatSuggestionDuration(24 * 3600, true));
        assertEquals("1d", UIUtilities.formatSuggestionDuration(36 * 3600 - 1, true));
        assertEquals("2d", UIUtilities.formatSuggestionDuration(36 * 3600, true));
        assertEquals("3d", UIUtilities.formatSuggestionDuration(60 * 3600, true));
    }

    @Test
    public void formatSuggestionDuration_showsDaysAndHours_whenAtLeastOneDay() {
        String result = UIUtilities.formatSuggestionDuration((26 * 60 + 29) * 60);
        assertEquals("1d 2h", result);
    }

    @Test
    public void formatSuggestionDuration_omitsHours_whenRoundedToWholeDay() {
        String result = UIUtilities.formatSuggestionDuration((23 * 60 + 58) * 60);
        assertEquals("1d", result);
    }
}
