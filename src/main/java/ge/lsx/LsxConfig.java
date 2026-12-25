package ge.lsx;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup(LsxConfig.GROUP)
public interface LsxConfig extends Config
{
	String GROUP = "lsx";

	@ConfigSection(
		name = "Your LSX account",
		description = "Link the plugin to your account on lsx.ge for trade logging, your GE slots and alerts",
		position = 0
	)
	String connection = "connection";

	@ConfigSection(
		name = "Overlays",
		description = "Prices and margins shown in game",
		position = 1
	)
	String overlays = "overlays";

	@ConfigSection(
		name = "Item lookup",
		description = "Prices and a chart for one item, in the sidebar",
		position = 2
	)
	String lookup = "lookup";

	@ConfigItem(
		keyName = "checkPriceMenu",
		name = "Right-click 'Check price'",
		description = "Add 'Check price' to the right-click menu of tradeable items. It opens the sidebar with the item's prices and a chart. Choosing it asks lsx.ge for that item's price history.",
		section = lookup,
		position = 0
	)
	default boolean checkPriceMenu()
	{
		return false;
	}

	@ConfigItem(
		keyName = "sidebarFollowsGe",
		name = "Follow the GE",
		description = "While you set up a GE offer, show that item in the sidebar too. With an API token its chart loads by itself; without one, nothing about the item is sent until you click 'Show price chart'.",
		section = lookup,
		position = 1
	)
	default boolean sidebarFollowsGe()
	{
		return true;
	}

	@ConfigItem(
		keyName = "apiToken",
		name = "API token",
		description = "Personal token from lsx.ge → Account → API tokens (starts with get_). Needed for trade logging, your GE slots and alerts. Prices work without it.",
		secret = true,
		section = connection,
		position = 1
	)
	default String apiToken()
	{
		return "";
	}

	@ConfigItem(
		keyName = "reportOffers",
		name = "Report GE trades",
		description = "Send your Grand Exchange offers (item, price, quantity filled, gp spent), your account name and account type to lsx.ge so fills are logged in your portfolio automatically. Needs an API token. Off by default.",
		section = connection,
		position = 2
	)
	default boolean reportOffers()
	{
		return false;
	}

	@ConfigItem(
		keyName = "chatNotifications",
		name = "Chat message on logged fill",
		description = "Show a chat message when a GE fill is logged to LSX",
		section = connection,
		position = 3
	)
	default boolean chatNotifications()
	{
		return true;
	}

	@ConfigItem(
		keyName = "inventoryOverlay",
		name = "Inventory overlay",
		description = "Show a value on items in your inventory",
		section = overlays,
		position = 0
	)
	default boolean inventoryOverlay()
	{
		return true;
	}

	@ConfigItem(
		keyName = "bankOverlay",
		name = "Bank overlay",
		description = "Show a value on items in your bank",
		section = overlays,
		position = 1
	)
	default boolean bankOverlay()
	{
		return false;
	}

	@ConfigItem(
		keyName = "overlayValue",
		name = "Overlay shows",
		description = "Which number to draw on items",
		section = overlays,
		position = 2
	)
	default OverlayValue overlayValue()
	{
		return OverlayValue.PROFIT;
	}

	@ConfigItem(
		keyName = "geHelper",
		name = "GE offer helper",
		description = "While setting up a GE offer, show current prices, profit after tax and fees, fill speed, 4h potential and, for items you hold, your break-even list price",
		section = overlays,
		position = 3
	)
	default boolean geHelper()
	{
		return true;
	}

	@ConfigItem(
		keyName = "offerWarnings",
		name = "Warn when an offer falls behind",
		description = "Chat message when one of your active GE offers is priced too far from the market to fill: a buy below what sellers are taking, or a sell above what buyers are paying",
		section = overlays,
		position = 4
	)
	default boolean offerWarnings()
	{
		return true;
	}

	@Range(min = 1, max = 50)
	@Units(Units.PERCENT)
	@ConfigItem(
		keyName = "offerWarnPercent",
		name = "Behind by at least",
		description = "How far from the market an offer must be before you're warned",
		section = overlays,
		position = 5
	)
	default int offerWarnPercent()
	{
		return 2;
	}

	@Range(min = 1, max = 24)
	@ConfigItem(
		keyName = "planHours",
		name = "Plan flips for (hours)",
		description = "How long the sidebar's flip plans give you to buy and sell (the website's planner uses 4 hours by default)",
		section = connection,
		position = 4
	)
	default int planHours()
	{
		return 4;
	}
}
