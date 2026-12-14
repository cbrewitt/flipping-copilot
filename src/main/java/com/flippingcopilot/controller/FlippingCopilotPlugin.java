package com.flippingcopilot.controller;

import net.runelite.api.gameval.InventoryID;

import com.flippingcopilot.config.FlippingCopilotConfig;
import com.flippingcopilot.model.*;
import com.flippingcopilot.rs.*;
import com.flippingcopilot.ui.*;
import com.flippingcopilot.ui.flipsdialog.FlipsDialogController;
import com.google.gson.Gson;
import com.google.inject.*;
import com.google.inject.name.Named;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.*;
import net.runelite.api.gameval.*;
import net.runelite.api.events.*;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.*;
import net.runelite.client.plugins.*;
import net.runelite.client.plugins.banktags.BankTagsPlugin;
import net.runelite.client.ui.*;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.ImageUtil;

import javax.inject.Inject;
import javax.swing.*;
import java.awt.image.BufferedImage;
import java.util.concurrent.*;

@Slf4j
@PluginDescriptor(
		name = "Flipping Copilot",
		description = "Your AI assistant for trading",
		internalName = "flipping-copilot",
		legacyDataDirectory = "flipping-copilot"
)
@PluginDependency(BankTagsPlugin.class)
public class FlippingCopilotPlugin extends Plugin {

	@Inject
	private FlippingCopilotConfig config;
	@Inject
	private Client client;
	@Inject
	private ClientThread clientThread;
	@Inject
	@Named("copilotExecutor")
	private ScheduledExecutorService executorService;
	@Inject
	private ClientToolbar clientToolbar;
	@Inject
	private Persistance persistance;
	@Inject
	private GrandExchange grandExchange;
	@Inject
	private GrandExchangeCollectHandler grandExchangeCollectHandler;
	@Inject
	private GrandExchangeOfferEventHandler offerEventHandler;
	@Inject
	private ItemSinkTracker itemSinkTracker;
	@Inject
	private AccountStatusManager accountStatusManager;
	@Inject
	private SuggestionController suggestionController;
	@Inject
	private SuggestionManager suggestionManager;
	@Inject
	private WebHookController webHookController;
	@Inject
	private KeybindHandler keybindHandler;
	@Inject
	private CopilotLoginController copilotLoginController;
	@Inject
	private OverlayManager overlayManager;
	@Inject
	private CopilotLoginRS copilotLoginRS;
	@Inject
	private HighlightController highlightController;
	@Inject
	private GameUiChangesHandler gameUiChangesHandler;
	@Inject
	private OsrsLoginManager osrsLoginManager;
	@Inject
	private FlipManager flipManager;
	@Inject
	private SessionManager sessionManager;
	@Inject
	private GrandExchangeUncollectedManager grandExchangeUncollectedManager;
	@Inject
	private TransactionManager transactionManager;
	@Inject
	private OfferManager offerManager;
	@Inject
	private GeOfferTooltipOverlay geOfferTooltipOverlay;
  	@Inject
	private MenuHandler menuHandler;
	@Inject
	private FlipsDialogController flipsDialogController;
	@Inject
	private SlotProfitColorizer slotProfitColorizer;
	@Inject
	private DumpsStreamController dumpsStreamController;
	@Inject
	private GrandExchangeOpenRS grandExchangeOpenRS;
	@Inject
	private OsrsLoginRS osrsLoginRS;
	@Inject
	private AccountSuggestionPreferencesRS accountPreferences;
	@Inject
	private FlippingCopilotConfigRS configRS;
	@Inject
	private InventorySlotTooltipOverlay inventorySlotTooltipOverlay;
	@Inject
	private InventoryPortfolioBadgeOverlay inventoryPortfolioBadgeOverlay;
	@Inject
	private PortfolioBankTabBadgeOverlay portfolioBankTabBadgeOverlay;
	@Inject
	private BankStateRS bankStateRS;
	@Inject
	private GeHistoryStateRS geHistoryStateRS;
	@Inject
	private PatchNotesController patchNotesController;
	@Inject
	private PortfolioBankTagController portfolioBankTagController;
	@Inject
	private PlayerLocationController playerLocationController;

	// We use our own ThreadPool since the default ScheduledExecutorService only has a single thread and we don't want to block it
	@Provides
	@Singleton
	@Named("copilotExecutor")
	public ScheduledExecutorService provideCustomExecutorService() {
		return Executors.newScheduledThreadPool(2);
	}

	@Provides
	@Singleton
	public ExecutorService provideExecutorService(@Named("copilotExecutor") ScheduledExecutorService scheduledExecutor) {
		return scheduledExecutor;
	}

	@Provides
	@Singleton
	public Persistance providePersistance(Gson gson) throws java.io.IOException {
		return new Persistance(gson, getPluginDirectory());
	}

	private MainPanel mainPanel;
	private StatsPanelV2 statsPanel;
	private NavigationButton navButton;
	private ScheduledFuture<?> sessionStatsTask;

	@Override
	protected void startUp() throws Exception {
		boolean hadExistingInstallation = persistance.hasExistingInstallation();
		keybindHandler.register();
		overlayManager.add(inventorySlotTooltipOverlay);
		overlayManager.add(geOfferTooltipOverlay);
		overlayManager.add(inventoryPortfolioBadgeOverlay);
		overlayManager.add(portfolioBankTabBadgeOverlay);
		portfolioBankTagController.startUp();
		highlightController.activate();
		// seems we need to delay instantiating the UI till here as otherwise the panels look different
		mainPanel = injector.getInstance(MainPanel.class);
		final BufferedImage icon = ImageUtil.loadImageResource(getClass(), "/icon-small.png");
		navButton = NavigationButton.builder()
				.tooltip("Flipping Copilot")
				.icon(icon)
				.priority(3)
				.panel(mainPanel)
				.build();
		clientToolbar.addNavigation(navButton);
		copilotLoginController.setLoginPanel(mainPanel.loginPanel);
		copilotLoginController.setMainPanel(mainPanel);
		suggestionController.setCopilotPanel(mainPanel.copilotPanel);
		suggestionController.setMainPanel(mainPanel);
		suggestionController.setLoginPanel(mainPanel.loginPanel);
		suggestionController.setSuggestionPanel(mainPanel.copilotPanel.suggestionPanel);
		grandExchangeCollectHandler.setSuggestionPanel(mainPanel.copilotPanel.suggestionPanel);
		statsPanel = mainPanel.copilotPanel.statsPanel;

		mainPanel.refresh();
		SwingUtilities.invokeLater(() -> patchNotesController.maybeShowOnStartup(mainPanel, hadExistingInstallation));

		if(osrsLoginManager.getInvalidStateDisplayMessage() == null) {
			flipManager.current().setIntervalAccount(null);
			flipManager.current().setIntervalStartTime(sessionManager.getCachedSessionData().startTime);
		}
		flipsDialogController.initDialog(SwingUtilities.getWindowAncestor(mainPanel));
		sessionStatsTask = executorService.scheduleAtFixedRate(() ->
			clientThread.invoke(() -> {
				boolean loginValid = osrsLoginManager.isValidLoginState();
				if (loginValid) {
					AccountStatus accStatus = accountStatusManager.getAccountStatus();
					boolean isFlipping = accStatus != null && accStatus.currentlyFlipping();
					long cashStack = accStatus == null ? 0 : accStatus.currentCashStack();
					if(sessionManager.updateSessionStats(isFlipping, cashStack)) {
						mainPanel.copilotPanel.statsPanel.refresh(false, copilotLoginRS.get().isLoggedIn() && osrsLoginManager.isValidLoginState());
					}
				}
			})
		, 2000, 1000, TimeUnit.MILLISECONDS);
	}

	@Override
	protected void shutDown() throws Exception {
		if (sessionStatsTask != null) {
			sessionStatsTask.cancel(false);
			sessionStatsTask = null;
		}
		overlayManager.remove(inventorySlotTooltipOverlay);
		overlayManager.remove(geOfferTooltipOverlay);
		overlayManager.remove(inventoryPortfolioBadgeOverlay);
		overlayManager.remove(portfolioBankTabBadgeOverlay);
		portfolioBankTagController.shutDown();
		offerManager.saveAll();
		highlightController.deactivateAndRemoveAll();
		clientThread.invokeLater(() -> slotProfitColorizer.resetAllSlots());
		clientToolbar.removeNavigation(navButton);
		if(copilotLoginRS.get().isLoggedIn()) {
			String displayName = osrsLoginManager.getLastDisplayName();
			Integer accountId = copilotLoginRS.get().getAccountId(displayName);
			if (accountId != null && accountId != -1) {
				webHookController.sendMessage(flipManager.current().calculateStats(sessionManager.getCachedSessionData().startTime, accountId), sessionManager.getCachedSessionData(), displayName, false);
			}
		}
		keybindHandler.unregister();
	}

	@Provides
	public FlippingCopilotConfig provideConfig(ConfigManager configManager) {
		return configManager.getConfig(FlippingCopilotConfig.class);
	}

	//---------------------------- Event Handlers ----------------------------//
	@Subscribe
	public void onGrandExchangeOfferChanged(GrandExchangeOfferChanged event) {
		offerEventHandler.onGrandExchangeOfferChanged(event);
		clientThread.invokeLater(() -> highlightController.redraw());
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event) {
		boolean inventoryChanged = event.getContainerId() == InventoryID.INV;
		boolean bankChanged = event.getContainerId() == InventoryID.BANK;

		if (bankChanged || (inventoryChanged && isBankOpen())) {
			bankStateRS.onGameTick();
			clientThread.invokeLater(() -> highlightController.redraw());
		}
		if (bankChanged && playerLocationController.isNearGE()) {
			suggestionManager.setSuggestionNeeded(true);
		}

		if (event.getContainerId() == InventoryID.INV && grandExchange.isOpen()) {
			suggestionManager.setSuggestionNeeded(true);
			clientThread.invokeLater(() -> highlightController.redraw());
		}
	}

	private boolean isBankOpen() {
		Widget bank = client.getWidget(InterfaceID.Bankmain.UNIVERSE);
		return bank != null && !bank.isHidden();
	}

    private void refreshLoginState() {
        OsrsLoginState next = osrsLoginRS.get().nextState(client);
        if (!next.equals(osrsLoginRS.get())) suggestionManager.reset();
        if (next.loggedIn && next.market != osrsLoginRS.get().market) {
            itemSinkTracker.reset();
            sessionManager.reset();
            suggestionManager.reset();
            accountStatusManager.reset();
            grandExchangeUncollectedManager.reset();
            offerManager.setViewedSlotItemId(-1);
            offerManager.setViewedSlotItemPrice(-1);
            offerManager.setLastViewedSlotItemId(-1);
            offerManager.setLastViewedSlotItemPrice(-1);
            highlightController.removeAll();
        }
        osrsLoginRS.set(next);
    }

	@Subscribe
	public void onGameTick(GameTick event) {
        refreshLoginState();
		bankStateRS.onGameTick();
		geHistoryStateRS.onGameTick(client);
		grandExchangeOpenRS.set(grandExchange.isOpen());

		suggestionController.onGameTick();
		offerEventHandler.onGameTick();
	}

	@Subscribe
	public void onBeforeRender(BeforeRender event) {
		gameUiChangesHandler.onBeforeRender(event);
	}

	@Subscribe
	public void onMenuOptionClicked(MenuOptionClicked event) {
		int slot = grandExchange.getOpenSlot();
		grandExchangeCollectHandler.handleCollect(event, slot);
		gameUiChangesHandler.handleMenuOptionClicked(event);
	}

	@Subscribe
	public void onScriptPostFired(ScriptPostFired e) {
		gameUiChangesHandler.onScriptPostFired(e);
	}

	@Subscribe
	public void onMenuEntryAdded(MenuEntryAdded event) {
		menuHandler.injectInventoryPortfolioMenuEntry(event);
		menuHandler.injectCopilotPriceGraphMenuEntry(event);
		menuHandler.injectConfirmMenuEntry(event);
		menuHandler.injectSlotActionSwapMenuEntry(event);
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event) {
		gameUiChangesHandler.onWidgetLoaded(event);
	}

	@Subscribe
	public void onWidgetClosed(WidgetClosed event) {
		gameUiChangesHandler.onWidgetClosed(event);
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event) {
		gameUiChangesHandler.onVarbitChanged(event);
	}

	@Subscribe
	public void onVarClientStrChanged(VarClientStrChanged event) {
		gameUiChangesHandler.onVarClientStrChanged(event);
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event) {
        refreshLoginState();
		switch (event.getGameState())
		{
			case LOGIN_SCREEN:
				itemSinkTracker.reset();
				sessionManager.reset();
				suggestionManager.reset();
				osrsLoginManager.reset();
				accountStatusManager.reset();
				grandExchangeUncollectedManager.reset();
				statsPanel.refresh(true, copilotLoginRS.get().isLoggedIn() && osrsLoginManager.isValidLoginState());
				mainPanel.refresh();
				break;
			case LOGGING_IN:
			case HOPPING:
			case CONNECTION_LOST:
				osrsLoginManager.setLastLoginTick(client.getTickCount());
				break;
			case LOGGED_IN:
				// we want to update the flips panel on login but unfortunately the display name
				// is not available immediately so schedule what we need to do here for in the future
				// todo: move to just using the accountHash which is available immediately to simply things
				clientThread.invokeLater(() -> {
					if (client.getGameState() != GameState.LOGGED_IN) {
						return true;
					}
					final String name = osrsLoginManager.getPlayerDisplayName();
					if(name == null || !accountPreferences.hasAccount()) {
						return false;
					}
					statsPanel.resetIntervalDropdownToSession();
					Integer accountId = copilotLoginRS.get().getAccountId(name);
					if (accountId != null && accountId != -1) {
						flipManager.current().setIntervalAccount(accountId);
					} else {
						flipManager.current().setIntervalAccount(null);
					}
					flipManager.current().setIntervalStartTime(sessionManager.getCachedSessionData().startTime);
					statsPanel.refresh(true, copilotLoginRS.get().isLoggedIn()  && osrsLoginManager.isValidLoginState());
					mainPanel.refresh();
					if(copilotLoginRS.get().isLoggedIn()) {
						transactionManager.scheduleSyncIn(0, osrsLoginManager.getAccountHash(), name);
					}
					return true;
				});
		}
	}

	@Subscribe
	public void onVarClientIntChanged(VarClientIntChanged event) {
		gameUiChangesHandler.onVarClientIntChanged(event);
	}

	@Subscribe
	public void onClientShutdown(ClientShutdown clientShutdownEvent) {
		log.debug("client shutdown event received");
		clientShutdownEvent.waitFor(accountPreferences.pendingWrites());
		offerManager.saveAll();
		if(copilotLoginRS.get().isLoggedIn()) {
			String displayName = osrsLoginManager.getLastDisplayName();
			Integer accountId = copilotLoginRS.get().getAccountId(displayName);
			if (accountId != null && accountId != -1) {
				webHookController.sendMessage(flipManager.current().calculateStats(sessionManager.getCachedSessionData().startTime, accountId), sessionManager.getCachedSessionData(), displayName, false);
			}
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event) {
		if (event.getGroup().equals("flippingcopilot")) {
			log.debug("copilot config changed event received");
			configRS.forceSet(config);
			if (event.getKey().equals("profitAmountColor") || event.getKey().equals("lossAmountColor")) {
				mainPanel.copilotPanel.statsPanel.refresh(true, copilotLoginRS.get().isLoggedIn() && osrsLoginManager.isValidLoginState());
			}
			if (event.getKey().equals("suggestionHighlights")) {
				clientThread.invokeLater(() -> highlightController.redraw());
			}
			if (event.getKey().equals("slotPriceColorEnabled")) {
				handleSlotPriceColorConfigChange();
			}
			if (event.getKey().equals("slotPriceProfitableColor") || event.getKey().equals("slotPriceUnprofitableColor")) {
				clientThread.invokeLater(() -> {
					slotProfitColorizer.updateAllSlots();
					highlightController.redraw();
				});
			}
			if (event.getKey().equals("portfolioBankTag")) {
				portfolioBankTagController.onConfigChanged();
			}
		}
	}

	private void handleSlotPriceColorConfigChange() {
		if (config.slotPriceColorEnabled()) {
			clientThread.invokeLater(() -> slotProfitColorizer.updateAllSlots());
		} else {
			clientThread.invokeLater(() -> slotProfitColorizer.resetAllSlots());
		}
	}
}
