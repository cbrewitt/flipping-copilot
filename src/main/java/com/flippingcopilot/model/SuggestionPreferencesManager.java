package com.flippingcopilot.model;

import com.flippingcopilot.controller.Persistance;
import com.flippingcopilot.rs.AccountSuggestionPreferencesRS;
import com.flippingcopilot.rs.ReactiveStateUtil;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.inject.name.Named;
import lombok.*;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Filepath;

import javax.inject.*;
import java.io.IOException;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.stream.*;

@Singleton
@Slf4j
public class SuggestionPreferencesManager {

    private static final int DEFAULT_TIMEFRAME = 5;
    private static final long DEFAULT_DUMP_MIN_PROFIT = 100_000;

    private final Filepath defaultProfilePath;
    public static final String PROFILE_SUFFIX = ".profile.json";

    // dependencies
    private final Persistance persistance;
    private final Gson gson;
    private final ScheduledExecutorService executorService;
    private final AccountSuggestionPreferencesRS osrsAccountPreferences;

    // state
    private ProfileSuggestionPreferences cachedPreferences;
    private Filepath selectedProfile;
    private List<Filepath> availableProfiles;

    @Getter
    @Setter
    private volatile boolean sellOnlyMode = false;

    @Inject
    public SuggestionPreferencesManager(Persistance persistance, Gson gson,
                                        @Named("copilotExecutor") ScheduledExecutorService executorService,
                                        AccountSuggestionPreferencesRS osrsAccountPreferences) {
        this.persistance = persistance;
        this.gson = gson;
        this.executorService = executorService;
        this.osrsAccountPreferences = osrsAccountPreferences;
        this.defaultProfilePath = persistance.getDirectory().joinSegment("Default profile.profile.json");
        loadAvailableProfiles();
        ReactiveStateUtil.derive(osrsAccountPreferences, AccountSuggestionPreferences::getSelectedProfile)
                .registerListener(ignored -> loadCurrentProfile());
        loadCurrentProfile();
        executorService.scheduleAtFixedRate(() -> {
            this.loadAvailableProfiles();
            this.loadCurrentProfile();
        }, 5L, 5L, TimeUnit.SECONDS);
    }

    public synchronized List<String> getAvailableProfiles() {
        return availableProfiles.stream().map(this::toDisplayName).collect(Collectors.toList());
    }

    public synchronized boolean isF2pOnlyMode() {
        return osrsAccountPreferences.get().isF2pOnlyMode();
    }

    public synchronized boolean isBuyAndHold() {
        return osrsAccountPreferences.get().isBuyAndHold();
    }

    public synchronized void setBuyAndHold(boolean buyAndHold) {
        osrsAccountPreferences.updateAndPersist(p -> p.setBuyAndHold(buyAndHold));
    }

    public synchronized boolean isSellFromBank() {
        return osrsAccountPreferences.get().isSellFromBank();
    }

    public synchronized void setSellFromBank(boolean sellFromBank) {
        osrsAccountPreferences.updateAndPersist(p -> p.setSellFromBank(sellFromBank));
    }

    public synchronized void setF2pOnlyMode(boolean f2pOnlyMode) {
        osrsAccountPreferences.updateAndPersist(p -> p.setF2pOnlyMode(f2pOnlyMode));
    }

    public synchronized void setTimeframe(int minutes, boolean custom) {
        osrsAccountPreferences.updateAndPersist(p -> p.selectTimeframe(minutes > 0 ? minutes : DEFAULT_TIMEFRAME, custom));
    }

    public synchronized int getCustomTimeframe() {
        AccountSuggestionPreferences p = osrsAccountPreferences.get();
        return p.getLastCustomTimeframe() == null ? p.getTimeframe() : p.getLastCustomTimeframe();
    }

    public synchronized boolean isCustomTimeframeSelected() {
        return osrsAccountPreferences.get().isCustomTimeframeSelected();
    }

    public synchronized int getTimeframe() {
        return osrsAccountPreferences.get().getTimeframe();
    }

    public synchronized void setRiskLevel(RiskLevel riskLevel) {
        osrsAccountPreferences.updateAndPersist(p -> p.setRiskLevel(riskLevel == null ? RiskLevel.MEDIUM : riskLevel));
    }

    public synchronized RiskLevel getRiskLevel() {
        return osrsAccountPreferences.get().getRiskLevel();
    }

    public synchronized void setReservedSlots(Integer reservedSlots) {
        Integer clamped = reservedSlots == null ? null : Math.max(0, Math.min(8, reservedSlots));
        osrsAccountPreferences.updateAndPersist(p -> p.setReservedSlots(clamped));
    }

    public synchronized Integer getReservedSlots() {
        return osrsAccountPreferences.get().getReservedSlots();
    }

    public synchronized int getEffectiveReservedSlots() {
        Integer reservedSlots = getReservedSlots();
        if (reservedSlots != null) {
            return reservedSlots;
        }
        boolean dumpAlertsEnabled = isReceiveDumpSuggestions();
        int timeframeMinutes = getTimeframe();
        return (dumpAlertsEnabled && timeframeMinutes <= 30) ? 1 : 0;
    }

    public synchronized void setMinPredictedProfit(Long minPredictedProfit) {
        osrsAccountPreferences.updateAndPersist(p -> p.setMinPredictedProfit(minPredictedProfit));
    }

    public synchronized Long getMinPredictedProfit() {
        return osrsAccountPreferences.get().getMinPredictedProfit();
    }

    public synchronized void setDumpMinPredictedProfit(Long dumpMinPredictedProfit) {
        osrsAccountPreferences.updateAndPersist(p -> p.setDumpMinPredictedProfit(dumpMinPredictedProfit));
    }

    public synchronized Long getDumpMinPredictedProfit() {
        return osrsAccountPreferences.get().getDumpMinPredictedProfit();
    }

    public synchronized Long getEffectiveDumpMinPredictedProfit() {
        if (!isReceiveDumpSuggestions()) {
            return null;
        }
        Long dumpMinPredictedProfit = getDumpMinPredictedProfit();
        return dumpMinPredictedProfit != null ? dumpMinPredictedProfit : DEFAULT_DUMP_MIN_PROFIT;
    }

    public synchronized void setReceiveDumpSuggestions(boolean receiveDumpSuggestions) {
        osrsAccountPreferences.updateAndPersist(p -> p.setReceiveDumpSuggestions(receiveDumpSuggestions));
    }

    public synchronized boolean isReceiveDumpSuggestions() {
        return osrsAccountPreferences.get().isReceiveDumpSuggestions();
    }

    public synchronized void setBlockedItems(Set<Integer> blockedItems) {
        List<Integer> toUnblock = cachedPreferences.blockedItemIds.stream().filter(i -> !blockedItems.contains(i)).collect(Collectors.toList());
        List<Integer> toBlock = blockedItems.stream().filter(i -> !cachedPreferences.blockedItemIds.contains(i)).collect(Collectors.toList());
        Consumer<ProfileSuggestionPreferences> update = (s) -> {
            s.blockedItemIds.removeIf(toUnblock::contains);
            toBlock.forEach(i -> {
                if(!s.blockedItemIds.contains(i)) {
                    s.blockedItemIds.add(i);
                }
            });
        };
        log.debug("blocking {}, unblocking {}", toBlock, toUnblock);
        update.accept(cachedPreferences);
        Filepath profile = selectedProfile;
        executorService.submit(() -> updateProfile(profile, update));
    }

    public synchronized void blockItem(int itemId) {
        Consumer<ProfileSuggestionPreferences> update = (s) -> {
            if(!s.blockedItemIds.contains(itemId)) {
                s.blockedItemIds.add(itemId);
            }
        };
        update.accept(cachedPreferences);
        Filepath profile = selectedProfile;
        executorService.submit(() -> updateProfile(profile, update));
        log.debug("blocked item {}", itemId);
    }

    public synchronized List<Integer> blockedItems() {
        return cachedPreferences.getBlockedItemIds();
    }

    public synchronized boolean isDefaultProfileSelected() {
        return defaultProfilePath.equals(selectedProfile);
    }

    public synchronized String getCurrentProfile() {
        return toDisplayName(selectedProfile);
    }

    public synchronized void setCurrentProfile(String name) {
        osrsAccountPreferences.updateAndPersist(p -> p.setSelectedProfile(name));
    }

    public synchronized void addProfile(String name) throws IOException {
        Filepath p;
        try {
            p = fromDisplayName(name);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid profile name: " + name, e);
        }
        createProfileFile(p);
        availableProfiles.add(p);
        setCurrentProfile(name);
    }

    private synchronized void updateProfile(Filepath profile, Consumer<ProfileSuggestionPreferences> changes) {
        Filepath lockFile = profile.getParent().joinSegment(profile.getFileName() + ".lock");
        Filepath tmpFile = profile.getParent().joinSegment(profile.getFileName() + ".tmp");
        try {
            ProfileSuggestionPreferences preferences;
            if (profile.exists()) {
                preferences = readProfile(profile);
            } else if (profile.equals(defaultProfilePath)) {
                preferences = new ProfileSuggestionPreferences();
            } else {
                return; // The profile was deleted while the edit was queued.
            }
            changes.accept(preferences);
            String toWrite = gson.toJson(preferences);
            // acquire <file>.lock
            try (FileChannel lockChannel = lockFile.openFileChannel(StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock l = lockChannel.lock()) {
                // write as .tmp file then re-name
                tmpFile.write(toWrite);
                tmpFile.moveTo(profile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                lockFile.deleteIfExists();
                tmpFile.deleteIfExists();
            }
        } catch (IOException e) {
            log.warn("error saving preferences json file {}", profile, e);
        }
    }

    private ProfileSuggestionPreferences readProfile(Filepath profile) throws IOException {
        try {
            ProfileSuggestionPreferences prefs = gson.fromJson(Persistance.readString(profile), ProfileSuggestionPreferences.class);
            if (prefs != null && prefs.blockedItemIds != null && !prefs.blockedItemIds.contains(null)) {
                return prefs;
            }
        } catch (JsonParseException e) {
            log.debug("Invalid profile {}, using an empty blocklist", profile, e);
        }
        return new ProfileSuggestionPreferences();
    }

    private synchronized void loadCurrentProfile() {
        String name = osrsAccountPreferences.get().getSelectedProfile();
        selectedProfile = availableProfiles.stream().filter(p -> toDisplayName(p).equals(name))
                .findFirst().orElse(defaultProfilePath);
        try {
            if (selectedProfile.exists()) {
                cachedPreferences = readProfile(selectedProfile);
            } else {
                cachedPreferences = new ProfileSuggestionPreferences();
            }
        } catch (IOException e) {
            log.error("reading profile {}", selectedProfile, e);
            cachedPreferences = new ProfileSuggestionPreferences();
        }
    }

    private synchronized void loadAvailableProfiles() {
        try (Stream<Filepath> paths = persistance.getDirectory().walk(1)) {
            availableProfiles = paths
                    .filter(p -> p.isFile() && p.getFileName().endsWith(PROFILE_SUFFIX))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            availableProfiles = new ArrayList<>();
            log.error("loading available profiles", e);
        }
        if (!availableProfiles.contains(defaultProfilePath)) {
            availableProfiles.add(0, defaultProfilePath);
        }
    }

    private String toDisplayName(Filepath p ) {
        return p == null ? null : p.getFileName().replaceAll("\\.profile\\.json$", "");
    }

    private Filepath fromDisplayName(String name) {
        return persistance.getDirectory().joinSegment(name + PROFILE_SUFFIX);
    }

    public synchronized void deleteSelectedProfile() throws IOException {
        Filepath lockFile = selectedProfile.getParent().joinSegment(selectedProfile.getFileName() + ".lock");
        try (FileChannel lockChannel = lockFile.openFileChannel(StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock l = lockChannel.lock()) {
            selectedProfile.delete();
        } finally {
            lockFile.deleteIfExists();
        }
        loadAvailableProfiles();
        setCurrentProfile(toDisplayName(defaultProfilePath));
    }

    private void createProfileFile(Filepath profile) throws IOException {
        Filepath lockFile = profile.getParent().joinSegment(profile.getFileName() + ".lock");
        Filepath tmpFile = profile.getParent().joinSegment(profile.getFileName() + ".tmp");
        String toWrite = "{}";
        // acquire <file>.lock
        try (FileChannel lockChannel = lockFile.openFileChannel(StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock l = lockChannel.lock()) {
            // write as .tmp file then re-name
            tmpFile.write(toWrite);
            tmpFile.moveTo(profile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            lockFile.deleteIfExists();
        }
    }

}
