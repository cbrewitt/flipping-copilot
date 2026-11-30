package com.flippingcopilot.rs;

import com.flippingcopilot.controller.Persistance;
import com.flippingcopilot.model.AccountSuggestionPreferences;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.inject.*;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Filepath;

import java.io.IOException;
import java.nio.file.*;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.Consumer;

@Singleton
@Slf4j
public class AccountSuggestionPreferencesRS extends ReactiveStateImpl<AccountSuggestionPreferences> {

    private final Persistance persistance;
    private final Gson gson;
    // RuneLite's single-thread executor runs account loads and saves in submission order.
    private final ScheduledExecutorService executorService;
    private final ReactiveState<Long> accountHashState;
    private Future<?> pendingIO;
    private Future<?> accountLoad;
    private volatile Long loadedAccountHash;

    @Inject
    public AccountSuggestionPreferencesRS(Persistance persistance, Gson gson,
                                          ScheduledExecutorService executorService,
                                          OsrsLoginRS osrsLoginRS) {
        super(new AccountSuggestionPreferences());
        this.persistance = persistance;
        this.gson = gson;
        this.executorService = executorService;
        this.accountHashState = ReactiveStateUtil.derive(osrsLoginRS, s -> s == null ? null : s.accountHash);
        this.accountHashState.registerListener(this::queueLoad);
        queueLoad(accountHashState.get());
    }

    private synchronized void queueLoad(Long accountHash) {
        accountLoad = executorService.submit(() -> loadAccountPreferences(accountHash));
        pendingIO = accountLoad;
    }

    public synchronized Future<?> pendingWrites() {
        return pendingIO;
    }

    /**
     * True once the current account's preferences are loaded. The hash is retained after logout, so preferences
     * remain editable and persistable for the last account seen in this client run.
     */
    public synchronized boolean hasAccount() {
        return accountLoad.isDone() && loadedAccountHash != null && loadedAccountHash.equals(accountHashState.get());
    }

    public synchronized void updateAndPersist(Consumer<AccountSuggestionPreferences> change) {
        if (hasAccount()) {
            AccountSuggestionPreferences preferences = get();
            change.accept(preferences);
            Long accountHash = loadedAccountHash;
            String json = gson.toJson(preferences);
            pendingIO = executorService.submit(() -> persist(json, accountHash));
            forceSet(preferences);
        }
    }

    private void persist(String toWrite, Long ah) {
        Filepath file = accountPreferencesPath(ah);
        Filepath tmpFile = file.getParent().joinSegment(file.getFileName() + ".tmp");
        try {
            try {
                tmpFile.write(toWrite);
                tmpFile.moveTo(file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                tmpFile.deleteIfExists();
            }
        } catch (IOException e) {
            log.warn("error saving account preferences json file {}", file, e);
        }
    }

    private void loadAccountPreferences(Long accountHash) {
        AccountSuggestionPreferences preferences = new AccountSuggestionPreferences();
        if (accountHash != null) {
            Filepath file = accountPreferencesPath(accountHash);
            try {
                if (file.exists()) {
                    preferences = gson.fromJson(Persistance.readString(file), AccountSuggestionPreferences.class);
                }
            } catch (IOException | JsonParseException e) {
                log.warn("error loading account preferences json file {}", file, e);
            }
        }
        if (Objects.equals(accountHash, accountHashState.get())) {
            loadedAccountHash = accountHash;
            forceSet(preferences == null ? new AccountSuggestionPreferences() : preferences);
        }
    }

    private Filepath accountPreferencesPath(Long accountHash) {
        return persistance.getDirectory().joinSegment("acc_" + accountHash + "_prefs.json");
    }
}
