package com.flippingcopilot.model;

import com.flippingcopilot.controller.*;
import com.flippingcopilot.rs.CopilotLoginRS;
import com.flippingcopilot.util.MutableReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import javax.inject.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;

import static com.flippingcopilot.util.FormatUtil.formatDurationSince;

@Slf4j
@Singleton
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class TransactionManager {

    private final Persistance persistance;

    // dependencies
    private final FlipManager flipManager;
    private final ScheduledExecutorService executorService;
    private final ApiRequestHandler api;
    private final CopilotLoginRS copilotLoginRS;
    private final OsrsLoginManager osrsLoginManager;

    // state
    private final ConcurrentMap<String, List<Transaction>> cachedUnAckedTransactions = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, AtomicBoolean> transactionSyncScheduled = new ConcurrentHashMap<>();

    public void syncUnAckedTransactions(long accountHash, String displayName, Market market) {

        long s = System.nanoTime();
        String key = storageKey(accountHash, market);
        List<Transaction> toSend;
        synchronized (this) {
            toSend = new ArrayList<>(getUnAckedTransactions(accountHash, displayName, market));
            if(toSend.isEmpty()) {
                transactionSyncScheduled.get(key).set(false);
                return;
            }
        }

        BiConsumer<Integer, List<FlipV2>> onSuccess = (userId, flips) -> {
            if(!flips.isEmpty()) {
                copilotLoginRS.addAccountIfMissing(flips.get(0).getAccountId(), displayName, userId, market);
            }
            flipManager.mergeFlips(flips, userId);
            log.info("sending {} transactions took {}", toSend.size(), formatDurationSince(s));
            synchronized (this) {
                List<Transaction> unAckedTransactions  = getUnAckedTransactions(accountHash, displayName, market);
                transactionSyncScheduled.get(key).set(false);
                toSend.forEach(unAckedTransactions::remove);
                persistance.storeUnAckedTransactions(unAckedTransactions, accountHash, market);
                if(!unAckedTransactions.isEmpty()) {
                    scheduleSyncIn(0, accountHash, displayName, market);
                }
            }
        };

        Consumer<HttpResponseException> onFailure = (e) -> {
            synchronized (this) {
                transactionSyncScheduled.get(key).set(false);
            }
            long currentAccountHash = osrsLoginManager.getAccountHash();
            if (copilotLoginRS.get().isLoggedIn() && (currentAccountHash == -1 || currentAccountHash == accountHash)) {
                log.warn("failed to send transactions to copilot server {}", e.getMessage(), e);
                scheduleSyncIn(10, accountHash, displayName, market);
            }
        };
        api.sendTransactionsAsync(toSend, accountHash, displayName, market, onSuccess, onFailure);
    }

    public long addTransaction(Transaction transaction, String displayName) {
        long accountHash = transaction.getAccountHash();
        Market market = transaction.getMarket() == null ? osrsLoginManager.getMarket() : transaction.getMarket();
        if (osrsLoginManager.isUnsupportedWorldType()) {
            log.debug("ignoring transaction for {} on unsupported world type(s)", displayName);
            return 0;
        }
        synchronized (this) {
            List<Transaction> unAckedTransactions = getUnAckedTransactions(accountHash, displayName, market);
            unAckedTransactions.add(transaction);
            persistance.storeUnAckedTransactions(unAckedTransactions, accountHash, market);
        }
        MutableReference<Long> profit = new MutableReference<>(0L);
        if (market == osrsLoginManager.getMarket() && OfferStatus.SELL.equals(transaction.getType())) {
            Integer accountId = copilotLoginRS.get().getAccountId(displayName);
            if (accountId != null && accountId != -1) {
                Long p = flipManager.current().estimateTransactionProfit(accountId, transaction);
                if (p != null) {
                    profit.setValue(p);
                }
            }
        }
        if (copilotLoginRS.get().isLoggedIn()) {
            scheduleSyncIn(0, accountHash, displayName, market);
        }
        return profit.getValue();
    }

    public List<Transaction> getUnAckedTransactions(long accountHash, String displayName) {
        return getUnAckedTransactions(accountHash, displayName, osrsLoginManager.getMarket());
    }

    // The display name is only needed to find a file stored by an older version, and to tell the server who is uploading.
    private List<Transaction> getUnAckedTransactions(long accountHash, String displayName, Market market) {
        return cachedUnAckedTransactions.computeIfAbsent(storageKey(accountHash, market), (k) -> persistance.loadUnAckedTransactions(accountHash, displayName, market));
    }

    public void scheduleSyncIn(int seconds, long accountHash, String displayName) {
        if (accountHash == -1) {
            return;
        }
        for (Market market : Market.values()) scheduleSyncIn(seconds, accountHash, displayName, market);
    }

    private synchronized void scheduleSyncIn(int seconds, long accountHash, String displayName, Market market) {
        AtomicBoolean scheduled = transactionSyncScheduled.computeIfAbsent(storageKey(accountHash, market), k -> new AtomicBoolean(false));
        if(scheduled.compareAndSet(false, true)) {
            log.info("scheduling {} attempt to sync {} transactions in {}s", displayName, getUnAckedTransactions(accountHash, displayName, market).size(), seconds);
            executorService.schedule(() ->  {
                this.syncUnAckedTransactions(accountHash, displayName, market);
            }, seconds, TimeUnit.SECONDS);
        } else {
            log.debug("skipping scheduling sync as already scheduled");
        }
    }

    private static String storageKey(long accountHash, Market market) {
        return market.storageKey(Long.toString(accountHash));
    }
}
