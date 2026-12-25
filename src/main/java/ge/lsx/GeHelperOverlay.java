package ge.lsx;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import javax.inject.Inject;
import net.runelite.api.ItemComposition;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

/**
 * While a GE offer is being set up, shows LSX's numbers for that item, and your break-even list price
 * if your portfolio says you hold some.
 */
class GeHelperOverlay extends OverlayPanel
{
	private static final Color GOLD = new Color(0xE0B341);

	private final LsxPlugin plugin;
	private final LsxConfig config;
	private final ItemManager itemManager;

	@Inject
	GeHelperOverlay(LsxPlugin plugin, LsxConfig config, ItemManager itemManager)
	{
		this.plugin = plugin;
		this.config = config;
		this.itemManager = itemManager;
		setPosition(OverlayPosition.TOP_LEFT);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (!config.geHelper())
		{
			return null;
		}
		int itemId = plugin.offerItem();
		if (itemId <= 0)
		{
			return null;
		}
		PriceInfo p = plugin.price(itemId);
		ItemComposition item = itemManager.getItemComposition(itemId);

		panelComponent.getChildren().add(TitleComponent.builder().text(item.getName()).color(GOLD).build());
		if (p == null && item.isMembers() && plugin.hasSummary() && !plugin.membersAccess())
		{
			panelComponent.getChildren().add(LineComponent.builder()
				.left("Members item: your LSX account has F2P access").build());
			return super.render(graphics);
		}
		for (ItemLines.Line l : ItemLines.of(p, plugin.holding(itemId), plugin.limitUse(itemId), plugin.signedIn()))
		{
			panelComponent.getChildren().add(l.value == null
				? LineComponent.builder().left(l.label).leftColor(l.color).build()
				: LineComponent.builder().left(l.label).right(l.value).rightColor(l.color).build());
		}
		return super.render(graphics);
	}
}
