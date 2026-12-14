package com.flippingcopilot.model;

import com.flippingcopilot.controller.Persistance;
import com.google.gson.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Filepath;

import javax.inject.*;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ScheduledExecutorService;

@Singleton
@Slf4j
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class SessionManager {

    public static final String SESSION_DATA_FILE_TEMPLATE = "%s_session_data.jsonl";

    private final Persistance persistance;
    private final OsrsLoginManager osrsLoginManager;
    private final ScheduledExecutorService executorService;
    private final Gson gson;

    private final Map<String, SessionData> cachedSessionData =  new HashMap<>();
    private final Map<String, Filepath> keyToFile = new HashMap<>();

    private Instant lastSessionUpdateTime;

    private String sessionKey() {
        String name = osrsLoginManager.getPlayerDisplayName();
        long accountHash = osrsLoginManager.getAccountHash();
        if (name == null || accountHash == -1) {
            return null;
        }
        Market market = osrsLoginManager.getMarket();
        String key = "acc_" + market.filePrefix + accountHash;
        // The display name is only needed to find a file stored by an older version.
        keyToFile.computeIfAbsent(key, k -> Persistance.migrateLegacyFile(
                sessionFile(Persistance.hashDisplayName(market.storageKey(name))), sessionFile(k)));
        return key;
    }

    public synchronized SessionData getCachedSessionData() {
        SessionData sd = getSessionData(sessionKey());
        return new SessionData(sd.startTime,  sd.durationMillis, sd.averageCash);
    }

    public synchronized void resetSession() {
        String key = sessionKey();
        SessionData sd = getSessionData(key);
        sd.startTime = (int) Instant.now().getEpochSecond();
        sd.averageCash = 0;
        sd.durationMillis = 0;
        saveAsync(key);
    }

    public synchronized boolean updateSessionStats(boolean currentlyFlipping, long cashStack) {
        String key = sessionKey();
        if (!currentlyFlipping || key == null) {
            lastSessionUpdateTime = null;
            return false;
        } else if (lastSessionUpdateTime == null) {
            lastSessionUpdateTime = Instant.now();
            return false;
        } else {
            SessionData sd = getSessionData(key);
            Instant now = Instant.now();
            long duration = Duration.between(lastSessionUpdateTime, now).toMillis();
            long newAverageCashStack = (cashStack * duration + sd.durationMillis * sd.averageCash) / (sd.durationMillis + duration);
            sd.durationMillis = sd.durationMillis + duration;
            lastSessionUpdateTime = now;
            sd.averageCash = newAverageCashStack;
            saveAsync(key);
            return true;
        }
    }

    private void saveAsync(String key) {
        executorService.submit(() -> {
            Filepath file = getFile(key);
            synchronized (file) {
                SessionData data = cachedSessionData.computeIfAbsent(key, this::load);
                try (BufferedWriter writer = file.openBufferedWriter()) {
                    String json = gson.toJson(data);
                    writer.write(json);
                    writer.newLine();
                } catch (IOException e) {
                    log.warn("error storing session data to file {}", file, e);
                }
            }
        });
    }

     private SessionData load(String key) {
        Filepath file = getFile(key);
        if (!file.exists()) {
            return new SessionData((int) Instant.now().getEpochSecond(), 0 ,0);
        }
        try (BufferedReader reader = file.openBufferedReader()) {
            SessionData sd =  gson.fromJson(reader, SessionData.class);
            if (sd != null) {
                return sd;
            }
        } catch (JsonSyntaxException | JsonIOException | IOException e) {
            log.warn("error loading session data json file {}", file, e);
        }
        return new SessionData((int) Instant.now().getEpochSecond(), 0 ,0);
    }

    private Filepath getFile(String key) {
        return keyToFile.computeIfAbsent(key, this::sessionFile);
    }

    private Filepath sessionFile(String name) {
        return persistance.getDirectory().joinSegment(String.format(SESSION_DATA_FILE_TEMPLATE, name));
    }

    private SessionData getSessionData(String key) {
         return cachedSessionData.computeIfAbsent(key, this::load);
    }

    public synchronized void reset() {
        lastSessionUpdateTime = null;
    }
}
