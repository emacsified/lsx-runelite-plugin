package ge.lsx;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.inject.Provides;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.GrandExchangeOffer;
import net.runelite.api.GrandExchangeOfferState;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.Player;
import net.runelite.api.WorldType;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.GrandExchangeOfferChanged;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.MenuOpened;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.task.Schedule;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.AsyncBufferedImage;

@Slf4j
@PluginDescriptor(
	name = "Lumbridge Stock Exchange",
	description = "LSX: margins on your items, flip suggestions, and optional auto-logging of GE trades to your LSX portfolio",
	tags = {"lsx", "grand exchange", "ge", "flipping", "prices", "margins", "merching", "stock exchange"}
)
public class LsxPlugin extends Plugin
{
	static final String VERSION = "1.5.0";

	// Raw ids rather than the deprecated Varbits/VarPlayer constants, to stay stable across API changes.
	private static final int VARBIT_ACCOUNT_TYPE = 1777;
	private static final String[] ACCOUNT_TYPES = {
		"normal", "ironman", "ultimate_ironman", "hardcore_ironman",
		"group_ironman", "hardcore_group_ironman", "unranked_group_ironman"
	};

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private LsxConfig config;

	@Inject
	private ApiClient api;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private ItemValueOverlay itemOverlay;

	@Inject
	private GeHelperOverlay geHelperOverlay;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private ItemManager itemManager;

	private LsxPanel panel;
	private NavigationButton navButton;

	/** Latest prices from the tracker, swapped atomically. */
	private volatile Map<Integer, PriceInfo> prices = Collections.emptyMap();
	/** What your LSX portfolio says you hold (with break-even list prices), from the panel summary. */
	private volatile Map<Integer, Holding> holdings = Collections.emptyMap();
	/** Buy limits you've used in the current 4-hour windows, from the panel summary. */
	private volatile Map<Integer, LimitUse> limits = Collections.emptyMap();
	private volatile boolean membersAccess;
	/**
	 * Logged in to a Hardcore world. Hardcore worlds have their own Grand Exchange, so everything switches to LSX's
	 * Hardcore market: its prices (no GE tax), and your Hardcore trades, GE slots, plans and portfolio, kept apart
	 * from the main game's.
	 */
	private volatile boolean hardcore;
	private volatile boolean summaryLoaded;
	/** Slot -> the offer we last warned about, so each falling-behind offer is mentioned once. Client thread only. */
	private final Map<Integer, String> warnedOffers = new HashMap<>();

	/** Offer snapshots waiting to be sent, keyed by slot. Client thread only. */
	private final Map<Integer, Map<String, Object>> pendingOffers = new LinkedHashMap<>();
	private boolean sessionPending;
	private String accountName;

	// Raw container and item ids, like the varbits above, to stay stable across API changes.
	private static final int INVENTORY = 93;
	private static final int BANK = 95;
	private static final int COINS = 995;
	/** GE interface, the item in the offer being set up, and the worn equipment interface. */
	private static final int GE_INTERFACE_GROUP = 465;
	private static final int VARP_CURRENT_GE_ITEM = 1151;
	private static final int EQUIPMENT_GROUP = 387;
	/** The GE item last shown in the sidebar, or 0 when no offer is being set up. Client thread. */
	private int followedItem;
	/** Coins in your inventory, and in your bank as last seen (-1 until the bank has been opened). Client thread. */
	private long inventoryCoins;
	private long bankCoins = -1;

	@Provides
	LsxConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(LsxConfig.class);
	}

	@Override
	protected void startUp()
	{
		overlayManager.add(itemOverlay);
		overlayManager.add(geHelperOverlay);
		panel = injector.getInstance(LsxPanel.class);
		navButton = NavigationButton.builder()
			.tooltip("Lumbridge Stock Exchange")
			.icon(icon())
			.priority(7)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navButton);
		refreshPrices();
		refreshPanel();
		clientThread.invoke(() ->
		{
			if (client.getGameState() == GameState.LOGGED_IN)
			{
				checkWorld();
				sessionPending = true;
				queueAllOffers();
			}
		});
	}

	@Override
	protected void shutDown()
	{
		overlayManager.remove(itemOverlay);
		overlayManager.remove(geHelperOverlay);
		clientToolbar.removeNavigation(navButton);
		pendingOffers.clear();
		warnedOffers.clear();
		prices = Collections.emptyMap();
		holdings = Collections.emptyMap();
		limits = Collections.emptyMap();
		summaryLoaded = false;
		hardcore = false;
		followedItem = 0;
		api.setHardcore(false);
		panel = null;
	}

	PriceInfo price(int itemId)
	{
		return prices.get(itemId);
	}

	Holding holding(int itemId)
	{
		return holdings.get(itemId);
	}

	boolean hardcore()
	{
		return hardcore;
	}

	/** Your use of this item's buy limit, or null if no window is open (or it has already reset). */
	LimitUse limitUse(int itemId)
	{
		LimitUse l = limits.get(itemId);
		return l != null && l.resetsAt > System.currentTimeMillis() / 1000 ? l : null;
	}

	boolean membersAccess()
	{
		return membersAccess;
	}

	boolean hasSummary()
	{
		return summaryLoaded;
	}

	boolean signedIn()
	{
		return api.hasToken();
	}

	// ------------------------------------------------------------------ game events

	@Subscribe
	public void onGameStateChanged(GameStateChanged e)
	{
		if (e.getGameState() == GameState.LOGGED_IN)
		{
			checkWorld();   // logging in and world hops both end here
			sessionPending = true;
		}
		else if (e.getGameState() == GameState.LOGIN_SCREEN)
		{
			pendingOffers.clear();
			warnedOffers.clear();
			accountName = null;
		}
	}

	/** Client thread: switch markets if you've moved between a Hardcore world and the main game. */
	private void checkWorld()
	{
		boolean hc = isHardcore(client.getWorldType());
		if (!api.setHardcore(hc))
		{
			return;
		}
		hardcore = hc;
		// The other market's numbers are wrong here; overlays wait for this one's.
		prices = Collections.emptyMap();
		holdings = Collections.emptyMap();
		limits = Collections.emptyMap();
		warnedOffers.clear();
		// Queued snapshots may mix both worlds' slots (the client replays slots around a hop), so start again from
		// the slots as they are now. Nothing is lost: LSX works from each slot's running totals.
		pendingOffers.clear();
		refreshPrices();
		refreshPanel();
		LsxPanel p = panel;
		if (p != null)
		{
			SwingUtilities.invokeLater(p::marketChanged);
		}
		queueAllOffers();
		if (config.chatNotifications())
		{
			chatMessageManager.queue(QueuedMessage.builder()
				.type(ChatMessageType.CONSOLE)
				.runeLiteFormattedMessage("<col=e0b341>LSX</col>: " + (hc
					? "Hardcore world: using Hardcore GE prices (no GE tax) and your Hardcore portfolio."
					: "Main game: using main GE prices and your main portfolio."))
				.build());
		}
	}

	static boolean isHardcore(java.util.Set<WorldType> types)
	{
		return types != null && types.contains(WorldType.HARDCORE_MAIN);
	}

	@Subscribe
	public void onGrandExchangeOfferChanged(GrandExchangeOfferChanged e)
	{
		GrandExchangeOffer offer = e.getOffer();
		if (offer.getState() == GrandExchangeOfferState.EMPTY)
		{
			warnedOffers.remove(e.getSlot());
		}
		if (!reporting())
		{
			return;
		}
		// The client clears all slots to EMPTY while logging in / hopping; those aren't real changes.
		if (client.getGameState() != GameState.LOGGED_IN && offer.getState() == GrandExchangeOfferState.EMPTY)
		{
			return;
		}
		pendingOffers.put(e.getSlot(), snapshot(e.getSlot(), offer));
	}

	@Subscribe
	public void onGameTick(GameTick tick)
	{
		if (sessionPending)
		{
			Player me = client.getLocalPlayer();
			if (me != null && me.getName() != null && client.getAccountHash() != -1)
			{
				sessionPending = false;
				accountName = me.getName();
				sendSession();
			}
		}
		flushOffers();
		followGe();
	}

	// ------------------------------------------------------------------ item lookup

	/** The item in the GE offer being set up, or 0 if there isn't one. Client thread. */
	int offerItem()
	{
		Widget ge = client.getWidget(GE_INTERFACE_GROUP, 0);
		return ge == null || ge.isHidden() ? 0 : Math.max(0, client.getVarpValue(VARP_CURRENT_GE_ITEM));
	}

	private void followGe()
	{
		int id = config.sidebarFollowsGe() ? offerItem() : 0;
		if (id != followedItem)
		{
			followedItem = id;
			if (id > 0)
			{
				showItem(id, false);
			}
		}
	}

	@Subscribe
	public void onMenuOpened(MenuOpened e)
	{
		if (!config.checkPriceMenu())
		{
			return;
		}
		MenuEntry[] entries = e.getMenuEntries();
		for (int i = entries.length - 1; i >= 0; i--)   // the top of the menu is the end of the array
		{
			int raw = itemOf(entries[i]);
			if (raw <= 0)
			{
				continue;
			}
			int id = itemManager.canonicalize(raw);   // notes and bank placeholders are the item itself
			if (price(id) == null)
			{
				continue;   // untradeable, or nobody trades it
			}
			client.getMenu().createMenuEntry(1)   // just above Cancel
				.setOption("Check price")
				.setTarget("<col=ff9040>" + itemManager.getItemComposition(id).getName() + "</col>")
				.setType(MenuAction.RUNELITE)
				.onClick(x -> showItem(id, true));
			return;
		}
	}

	/** The item a menu entry is about: in a container, worn, or on the ground. 0 or less if it isn't about one. */
	static int itemOf(MenuEntry e)
	{
		switch (e.getType())
		{
			case GROUND_ITEM_FIRST_OPTION:
			case GROUND_ITEM_SECOND_OPTION:
			case GROUND_ITEM_THIRD_OPTION:
			case GROUND_ITEM_FOURTH_OPTION:
			case GROUND_ITEM_FIFTH_OPTION:
			case EXAMINE_ITEM_GROUND:
				return e.getIdentifier();
			default:
				break;
		}
		if (e.getItemId() > 0)
		{
			return e.getItemId();
		}
		Widget w = e.getWidget();
		if (w == null)
		{
			return 0;
		}
		if (w.getItemId() <= 0 && w.getId() >>> 16 == EQUIPMENT_GROUP)
		{
			w = w.getChild(1);   // a worn slot keeps its item in a child
		}
		return w == null ? 0 : w.getItemId();
	}

	/** Client thread. {@code asked}: picked with Check price, so open the sidebar too. */
	private void showItem(int itemId, boolean asked)
	{
		LsxPanel p = panel;
		NavigationButton nav = navButton;
		if (p == null)
		{
			return;
		}
		String name = itemManager.getItemComposition(itemId).getName();
		AsyncBufferedImage icon = itemManager.getImage(itemId);
		SwingUtilities.invokeLater(() ->
		{
			p.showItem(itemId, name, icon, asked);
			if (asked)
			{
				clientToolbar.openPanel(nav);
			}
		});
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged e)
	{
		int id = e.getContainerId();
		if (id != INVENTORY && id != BANK)
		{
			return;
		}
		long coins = coinsIn(e.getItemContainer());
		if (id == INVENTORY)
		{
			inventoryCoins = coins;
		}
		else
		{
			bankCoins = coins;
		}
		long known = inventoryCoins + Math.max(0, bankCoins);
		LsxPanel p = panel;
		if (p != null)
		{
			boolean withBank = bankCoins >= 0;
			SwingUtilities.invokeLater(() -> p.setKnownCoins(known, withBank));
		}
	}

	private static long coinsIn(ItemContainer c)
	{
		long n = 0;
		if (c != null)
		{
			for (Item it : c.getItems())
			{
				if (it.getId() == COINS)
				{
					n += it.getQuantity();
				}
			}
		}
		return n;
	}

	/**
	 * Asks LSX for a flip plan for {@code cash} coins and the GE slots that are free right now. Only runs when the
	 * user clicks Plan in the sidebar (with an API token); sends the amount, free slot count, hours and world type.
	 */
	void planFlips(long cash)
	{
		LsxPanel p = panel;
		if (p == null || !api.hasToken())
		{
			return;
		}
		clientThread.invoke(() ->
		{
			boolean loggedIn = client.getGameState() == GameState.LOGGED_IN;
			boolean members = !loggedIn || client.getWorldType().contains(WorldType.MEMBERS);
			int free = members ? 8 : 3;
			GrandExchangeOffer[] offers = loggedIn ? client.getGrandExchangeOffers() : null;
			if (offers != null)
			{
				int usable = Math.min(offers.length, members ? 8 : 3);
				free = 0;
				for (int i = 0; i < usable; i++)
				{
					if (offers[i] == null || offers[i].getState() == GrandExchangeOfferState.EMPTY)
					{
						free++;
					}
				}
			}
			String path = "/api/plugin/plan?cash=" + cash + "&slots=" + free + "&hours=" + config.planHours()
				+ "&members=" + members;
			int freeSlots = free;
			api.get(api.inMarket(path),
				plan -> SwingUtilities.invokeLater(() -> p.showPlan(plan, freeSlots, loggedIn)),
				err -> SwingUtilities.invokeLater(() -> p.showPlanError(err)));
		});
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged e)
	{
		if (!LsxConfig.GROUP.equals(e.getGroup()))
		{
			return;
		}
		if ("apiToken".equals(e.getKey()))
		{
			api.resetPricesCache();
			refreshPrices();
			refreshPanel();
			clientThread.invoke(() -> sessionPending = client.getGameState() == GameState.LOGGED_IN);
		}
		if ("reportOffers".equals(e.getKey()) && config.reportOffers())
		{
			// Just switched on: send the current state of every slot so in-progress offers are tracked.
			clientThread.invoke(this::queueAllOffers);
		}
	}

	// ------------------------------------------------------------------ offer reporting

	/** Offers are only ever looked at for reporting when the user switched it on and gave us their own token. */
	private boolean reporting()
	{
		return config.reportOffers() && api.hasToken();
	}

	private void queueAllOffers()
	{
		if (!reporting() || client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}
		GrandExchangeOffer[] offers = client.getGrandExchangeOffers();
		if (offers == null)
		{
			return;
		}
		for (int slot = 0; slot < offers.length; slot++)
		{
			if (offers[slot] != null)
			{
				pendingOffers.put(slot, snapshot(slot, offers[slot]));
			}
		}
	}

	private static Map<String, Object> snapshot(int slot, GrandExchangeOffer o)
	{
		Map<String, Object> m = new HashMap<>();
		m.put("slot", slot);
		m.put("state", o.getState().name());
		m.put("item_id", o.getItemId());
		m.put("price", o.getPrice());
		m.put("total_qty", o.getTotalQuantity());
		m.put("filled_qty", o.getQuantitySold());
		m.put("spent", o.getSpent());
		return m;
	}

	/** Sends queued snapshots in one batch (called every tick, so login's burst of 8 events is one request). */
	private void flushOffers()
	{
		if (pendingOffers.isEmpty())
		{
			return;
		}
		long hash = client.getAccountHash();
		if (hash == -1 || client.getGameState() != GameState.LOGGED_IN)
		{
			return; // keep them until we know which account they belong to
		}
		if (!api.configured() || !api.hasToken())
		{
			pendingOffers.clear();
			return;
		}
		List<Map<String, Object>> batch = new ArrayList<>(pendingOffers.values());
		pendingOffers.clear();
		Map<String, Object> body = new HashMap<>();
		body.put("account_hash", Long.toString(hash));
		body.put("account_name", accountName);
		body.put("offers", batch);
		api.post(api.inMarket("/api/plugin/offers"), body, this::onFills,
			err -> log.debug("LSX: offer report failed: {}", err));
	}

	private void onFills(JsonObject resp)
	{
		if (!resp.has("fills") || resp.getAsJsonArray("fills").size() == 0)
		{
			return;
		}
		if (config.chatNotifications())
		{
			clientThread.invoke(() ->
			{
				for (JsonElement el : resp.getAsJsonArray("fills"))
				{
					JsonObject f = el.getAsJsonObject();
					String name = itemManager.getItemComposition(f.get("item_id").getAsInt()).getName();
					String verb = "buy".equals(f.get("side").getAsString()) ? "Bought" : "Sold";
					chatMessageManager.queue(QueuedMessage.builder()
						.type(ChatMessageType.CONSOLE)
						.runeLiteFormattedMessage("<col=e0b341>LSX</col>: logged " + verb.toLowerCase() + " "
							+ Format.full(f.get("qty").getAsLong()) + " x " + name + " @ "
							+ Format.full(f.get("price").getAsLong()) + " gp")
						.build());
				}
			});
		}
		refreshPanel();
	}

	private void sendSession()
	{
		if (!api.configured() || !api.hasToken())
		{
			return;
		}
		int type = client.getVarbitValue(VARBIT_ACCOUNT_TYPE);
		Map<String, Object> body = new HashMap<>();
		body.put("account_hash", Long.toString(client.getAccountHash()));
		body.put("name", accountName);
		body.put("account_type", type >= 0 && type < ACCOUNT_TYPES.length ? ACCOUNT_TYPES[type] : null);
		body.put("is_member", client.getWorldType().contains(WorldType.MEMBERS));
		body.put("plugin_version", VERSION);
		api.post("/api/plugin/session", body, r -> refreshPanel(),
			err -> log.debug("LSX: session report failed: {}", err));
	}

	// ------------------------------------------------------------------ background refresh

	@Schedule(period = 60, unit = ChronoUnit.SECONDS, asynchronous = true)
	public void refreshPrices()
	{
		if (!api.configured())
		{
			return;
		}
		boolean hc = api.hardcore();
		api.fetchPrices(map ->
		{
			if (api.hardcore() != hc)
			{
				return;   // you changed worlds while this was loading; a fresh request is on its way
			}
			if (map != null)
			{
				prices = map;
				log.debug("LSX: loaded {} prices", map.size());
			}
			LsxPanel p = panel;
			if (p != null)
			{
				SwingUtilities.invokeLater(p::pricesUpdated);
			}
			clientThread.invoke(this::checkOffers);
		}, err -> log.debug("LSX: price refresh failed: {}", err));
	}

	@Schedule(period = 60, unit = ChronoUnit.SECONDS, asynchronous = true)
	public void refreshPanel()
	{
		LsxPanel p = panel;
		if (p == null)
		{
			return;
		}
		if (!api.hasToken())
		{
			holdings = Collections.emptyMap();
			limits = Collections.emptyMap();
			summaryLoaded = false;
			boolean hc = hardcore;
			SwingUtilities.invokeLater(() -> p.showSignedOut(api.webUrl(), hc));
			return;
		}
		boolean hcAsked = hardcore;
		api.get(ApiClient.inMarket("/api/plugin/summary", hcAsked),
			summary ->
			{
				if (hardcore != hcAsked)
				{
					return;   // changed worlds while this was loading; a fresh request is on its way
				}
				holdings = ApiClient.parseHoldings(summary);
				limits = ApiClient.parseLimits(summary);
				membersAccess = ApiClient.membersAccess(summary);
				summaryLoaded = true;
				boolean hc = hardcore;
				SwingUtilities.invokeLater(() -> p.update(summary, hc));
			},
			err -> SwingUtilities.invokeLater(() -> p.showStatus(err, true)));
	}

	// ------------------------------------------------------------------ offer warnings

	/** Chat warning for active offers priced too far from the market to fill. Client thread. */
	void checkOffers()
	{
		if (!config.offerWarnings() || client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}
		GrandExchangeOffer[] offers = client.getGrandExchangeOffers();
		if (offers == null)
		{
			return;
		}
		for (int slot = 0; slot < offers.length; slot++)
		{
			GrandExchangeOffer o = offers[slot];
			if (o == null)
			{
				continue;
			}
			boolean buying = o.getState() == GrandExchangeOfferState.BUYING;
			if (!buying && o.getState() != GrandExchangeOfferState.SELLING)
			{
				warnedOffers.remove(slot);
				continue;
			}
			Double behind = behindPercent(buying, o.getPrice(), prices.get(o.getItemId()));
			if (behind == null || behind < config.offerWarnPercent())
			{
				warnedOffers.remove(slot); // back in line with the market; warn again if it slips later
				continue;
			}
			String key = o.getItemId() + ":" + o.getPrice() + ":" + buying;
			if (key.equals(warnedOffers.get(slot)))
			{
				continue;
			}
			warnedOffers.put(slot, key);
			PriceInfo p = prices.get(o.getItemId());
			String name = itemManager.getItemComposition(o.getItemId()).getName();
			String text = buying
				? "your buy offer for " + name + " at " + Format.full((long) o.getPrice()) + " is "
					+ String.format("%.1f", behind) + "% under the market (sellers are taking " + Format.full(p.low) + "), so it may not fill"
				: "your sell offer for " + name + " at " + Format.full((long) o.getPrice()) + " is "
					+ String.format("%.1f", behind) + "% over the market (buyers are paying " + Format.full(p.high) + "), so it may not fill";
			chatMessageManager.queue(QueuedMessage.builder()
				.type(ChatMessageType.CONSOLE)
				.runeLiteFormattedMessage("<col=e0b341>LSX</col>: " + text)
				.build());
		}
	}

	/**
	 * How far (in %) an offer sits on the wrong side of the market: a buy below the instant-sell price,
	 * or a sell above the instant-buy price. Null when unknown or not behind.
	 */
	static Double behindPercent(boolean buying, long offerPrice, PriceInfo p)
	{
		if (p == null || offerPrice <= 0)
		{
			return null;
		}
		if (buying)
		{
			return p.low != null && p.low > offerPrice ? (p.low - offerPrice) * 100.0 / offerPrice : null;
		}
		return p.high != null && p.high > 0 && offerPrice > p.high ? (offerPrice - p.high) * 100.0 / p.high : null;
	}

	/** The LSX gold coin (same as the lsx.ge logo), drawn at sidebar size. */
	static BufferedImage icon()
	{
		BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setPaint(new RadialGradientPaint(new Point2D.Float(5.6f, 4.8f), 10f,
			new float[]{0f, 0.35f, 0.75f, 1f},
			new Color[]{new Color(0xFFF3C4), new Color(0xF1C95A), new Color(0xC8952A), new Color(0x9C6F17)}));
		g.fill(new Ellipse2D.Float(0.5f, 0.5f, 15f, 15f));
		g.setStroke(new BasicStroke(1.2f));
		g.setColor(new Color(120, 80, 10, 170));
		g.draw(new Ellipse2D.Float(1.1f, 1.1f, 13.8f, 13.8f));
		g.setStroke(new BasicStroke(0.8f));
		g.setColor(new Color(120, 80, 10, 110));
		g.draw(new Ellipse2D.Float(3.4f, 3.4f, 9.2f, 9.2f));
		g.dispose();
		return img;
	}
}
