package com.flippingcopilot.model;

import joptsimple.internal.Strings;
import lombok.*;

import java.util.*;


@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
@ToString
public class CopilotLoginState {

    public LoginResponse loginResponse = null;
    public Map<Market, Set<Integer>> historyAccounts = new EnumMap<>(Market.class);
    public Map<String,Integer> displayNameToAccountId = new HashMap<>();
    public Map<Integer, String> accountIdToDisplayName = new HashMap<>();

    public int getUserId() {
        return loginResponse != null ? loginResponse.getUserId() : -1;
    }

    public boolean isLoggedIn() {
        return loginResponse != null && !Strings.isNullOrEmpty(loginResponse.jwt);
    }

    public Set<Integer> accountIds() {
        return accountIdToDisplayName.keySet();
    }

    public String getJwtToken() {
        return !isLoggedIn() ? null : loginResponse.getJwt();
    }

    public Integer getAccountId(String displayName) {
        if(displayName == null) {
            return null;
        }
        return displayNameToAccountId.getOrDefault(displayName, -1);
    }

    public String getDisplayName(Integer accountId) {
        if(accountId == null){
            return null;
        }
        return accountIdToDisplayName.getOrDefault(accountId, "Unknown");
    }

    /**
     * Returns the state with the account listed for the market under the display name, or this state if it
     * already is. The server keeps an account when its character changes display name, so a known account
     * can arrive with a new one.
     */
    public CopilotLoginState withAccount(Integer accountId, String displayName, Market market) {
        boolean listed = historyAccounts.getOrDefault(market, Collections.emptySet()).contains(accountId);
        if (listed && Objects.equals(displayName, accountIdToDisplayName.get(accountId))) {
            return this;
        }
        CopilotLoginState updated = copy();
        updated.historyAccounts.computeIfAbsent(market, m -> new HashSet<>()).add(accountId);
        String previous = updated.accountIdToDisplayName.put(accountId, displayName);
        if (previous != null && !previous.equals(displayName)) {
            updated.displayNameToAccountId.remove(previous, accountId);
        }
        updated.displayNameToAccountId.put(displayName, accountId);
        return updated;
    }

    public CopilotLoginState copy() {
        CopilotLoginState copy = new CopilotLoginState();
        copy.loginResponse = loginResponse;
        copy.displayNameToAccountId.putAll(displayNameToAccountId);
        copy.accountIdToDisplayName.putAll(accountIdToDisplayName);
        historyAccounts.forEach((m, ids) -> copy.historyAccounts.put(m, new HashSet<>(ids)));
        return copy;
    }
}
