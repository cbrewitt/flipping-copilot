package com.flippingcopilot.model;

import com.flippingcopilot.controller.Persistance;
import com.flippingcopilot.rs.*;
import com.google.gson.Gson;
import net.runelite.client.util.Filepath;
import org.junit.*;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Constructor;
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
