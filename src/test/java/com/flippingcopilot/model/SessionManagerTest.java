package com.flippingcopilot.model;

import com.flippingcopilot.controller.DoesNothingExecutorService;
import com.flippingcopilot.controller.Persistance;
import com.google.gson.Gson;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.WorldType;
import net.runelite.client.util.Filepath;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.EnumSet;

import static org.junit.Assert.*;

public class SessionManagerTest {
    private static final long ACCOUNT_HASH = -6148914691236517206L;

    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void sessionStoredUnderTheDisplayNameMovesToTheAccountHash() throws Exception {
        Constructor<Filepath> constructor = Filepath.class.getDeclaredConstructor(Path.class, Path.class);
        constructor.setAccessible(true);
        Path path = folder.getRoot().toPath();
        Persistance persistance = new Persistance(new Gson(), constructor.newInstance(path, path));
        Filepath legacy = persistance.getDirectory().joinSegment(Persistance.hashDisplayName("Player") + "_session_data.jsonl");
        Filepath file = persistance.getDirectory().joinSegment("acc_" + ACCOUNT_HASH + "_session_data.jsonl");
        legacy.write("{\"start_time\":123,\"duration_millis\":4,\"average_cash\":5}\n");

        assertEquals(123, sessionManager(persistance, ACCOUNT_HASH, "Player").getCachedSessionData().startTime);
        assertFalse(legacy.exists());
        assertTrue(file.exists());
        // after a rename the account hash still finds it
        assertEquals(123, sessionManager(persistance, ACCOUNT_HASH, "Renamed").getCachedSessionData().startTime);
        // another account does not
        assertNotEquals(123, sessionManager(persistance, ACCOUNT_HASH + 1, "Player").getCachedSessionData().startTime);
    }

    private static SessionManager sessionManager(Persistance persistance, long accountHash, String displayName) {
        Player player = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, args) -> method.getName().equals("getName") ? displayName : null);
        Client client = (Client) Proxy.newProxyInstance(Client.class.getClassLoader(), new Class<?>[]{Client.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getAccountHash": return accountHash;
                case "getLocalPlayer": return player;
                case "getWorldType": return EnumSet.noneOf(WorldType.class);
                default: return null;
            }
        });
        return new SessionManager(persistance, new OsrsLoginManager(client), new DoesNothingExecutorService(), new Gson());
    }
}
