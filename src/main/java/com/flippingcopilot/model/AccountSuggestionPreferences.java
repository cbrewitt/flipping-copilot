package com.flippingcopilot.model;

import lombok.Data;

import java.util.List;

@Data
public class AccountSuggestionPreferences {
    public static final List<Integer> TIMEFRAME_PRESETS = List.of(5, 30, 2 * 60, 8 * 60, 24 * 60);

    public int timeframe = 5;
    private Integer lastCustomTimeframe;
    private boolean customTimeframeSelected;
    public boolean buyAndHold = true;
    public boolean sellFromBank = true;
    public boolean f2pOnlyMode = false;
    public RiskLevel riskLevel = RiskLevel.MEDIUM;
    public Integer reservedSlots = null;
    public boolean receiveDumpSuggestions = false;
    public Long minPredictedProfit = null;
    public Long dumpMinPredictedProfit = null;
    public String selectedProfile = null;

    public boolean isCustomTimeframeSelected() {
        return customTimeframeSelected || !TIMEFRAME_PRESETS.contains(timeframe);
    }

    public void selectTimeframe(int minutes, boolean custom) {
        if (custom) {
            lastCustomTimeframe = minutes;
        } else if (lastCustomTimeframe == null && isCustomTimeframeSelected()) {
            // Older preferences stored only the active interval.
            lastCustomTimeframe = timeframe;
        }
        timeframe = minutes;
        customTimeframeSelected = custom;
    }
}
