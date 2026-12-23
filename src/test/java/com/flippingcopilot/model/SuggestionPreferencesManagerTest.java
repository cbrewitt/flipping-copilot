package com.flippingcopilot.model;

import com.flippingcopilot.controller.Persistance;
import com.flippingcopilot.rs.*;
import com.google.gson.Gson;
import net.runelite.client.util.Filepath;
import org.junit.*;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.Assert.*;

public class SuggestionPreferencesManagerTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
    private OsrsLoginRS login;
    private AccountSuggestionPreferencesRS accounts;
    private SuggestionPreferencesManager profiles;

    @Before public void startClient() throws Exception {
        Path path = folder.getRoot().toPath();
        Constructor<Filepath> constructor = Filepath.class.getDeclaredConstructor(Path.class, Path.class);
        constructor.setAccessible(true);
        Gson gson = new Gson();
        Persistance persistence = new Persistance(gson, constructor.newInstance(path, path));
        login = new OsrsLoginRS();
        accounts = new AccountSuggestionPreferencesRS(persistence, gson, executor, login);
        profiles = new SuggestionPreferencesManager(persistence, gson, executor, accounts);
    }

    @After public void close() {
        executor.shutdownNow();
    }

    private void logIn(long hash) throws Exception {
        login.set(OsrsLoginState.builder().loggedIn(true).accountHash(hash).build());
        accounts.pendingWrites().get(5, TimeUnit.SECONDS);
    }

    @Test public void corruptProfileStartsEmptyAndCanSaveNewItems() throws Exception {
        Files.write(folder.getRoot().toPath().resolve("Default profile.profile.json"), new byte[256]);
        startClient();
        assertTrue(profiles.blockedItems().isEmpty());

        profiles.blockItem(4151);
        executor.submit(() -> {}).get(5, TimeUnit.SECONDS);
        startClient();
        assertEquals(List.of(4151), profiles.blockedItems());
    }

    @Test public void emptyOrMalformedProfileAlwaysHasUsableBlocklist() throws Exception {
        Path file = folder.getRoot().toPath().resolve("Default profile.profile.json");
        for (String contents : List.of("", "null", "{", "\"bad profile\"", "{\"blockedItemIds\":null}",
                "{\"blockedItemIds\":[null]}")) {
            Files.writeString(file, contents);
            startClient();
            assertTrue(profiles.blockedItems().isEmpty());
            assertEquals(contents, Files.readString(file));
        }
    }

    @Test public void restoresCustomTimeframesAcrossPresetsAndAccountChanges() throws Exception {
        logIn(1);
        profiles.setTimeframe(75, true);
        profiles.setTimeframe(30, false);
        assertEquals(30, profiles.getTimeframe());
        assertFalse(profiles.isCustomTimeframeSelected());
        assertEquals(75, profiles.getCustomTimeframe());

        logIn(2);
        assertEquals(5, profiles.getCustomTimeframe());
        profiles.setTimeframe(30, true);
        accounts.pendingWrites().get(5, TimeUnit.SECONDS);

        startClient();
        logIn(1);
        profiles.setTimeframe(profiles.getCustomTimeframe(), true);
        assertEquals(75, profiles.getTimeframe());
        assertTrue(profiles.isCustomTimeframeSelected());

        logIn(2);
        assertTrue(profiles.isCustomTimeframeSelected());
        assertEquals(30, profiles.getCustomTimeframe());
    }

    @Test public void remembersAnExistingCustomTimeframeOnFirstPresetSelection() {
        AccountSuggestionPreferences prefs = new Gson().fromJson("{\"timeframe\":95}", AccountSuggestionPreferences.class);
        prefs.selectTimeframe(5, false);
        prefs.selectTimeframe(30, false);
        assertEquals(Integer.valueOf(95), prefs.getLastCustomTimeframe());
        assertEquals(30, prefs.getTimeframe());
    }

    @Test public void restoresTheCharactersSelectionAndBlocklist() throws Exception {
        logIn(1);
        profiles.addProfile("Main");
        profiles.setMinPredictedProfit(50_000L);
        profiles.blockItem(4151);
        logIn(2);
        assertTrue(profiles.isDefaultProfileSelected());
        assertNull(profiles.getMinPredictedProfit());
        profiles.addProfile("Alt");
        profiles.blockItem(995);
        logIn(1);
        assertEquals("Main", profiles.getCurrentProfile());
        assertEquals(List.of(4151), profiles.blockedItems());
        profiles.setCurrentProfile("Alt");
        accounts.pendingWrites().get(5, TimeUnit.SECONDS);

        startClient();
        logIn(1);
        assertEquals("Alt", profiles.getCurrentProfile());
        assertEquals(Long.valueOf(50_000), profiles.getMinPredictedProfit());
        assertEquals(List.of(995), profiles.blockedItems());
        profiles.deleteSelectedProfile();
        logIn(2);
        assertTrue(profiles.isDefaultProfileSelected());
        assertTrue(profiles.blockedItems().isEmpty());
    }
}
