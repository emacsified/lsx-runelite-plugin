package ge.lsx;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.inject.Inject;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.Container;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.util.AsyncBufferedImage;
import net.runelite.client.util.LinkBrowser;

/**
 * Side panel: connection status, a flip planner for your coins and free GE slots, your live GE slots, recently
 * logged trades, top flips and alerts. Data comes from one /api/plugin/summary call per minute; plans are made
 * only when you click Plan.
 */
class LsxPanel extends PluginPanel
{
	private static final Color GOLD = new Color(0xE0B341);
	private static final Color UP = new Color(0x2FBF71);
	private static final Color DOWN = new Color(0xEF5350);

	private final LsxPlugin plugin;
	private final String defaultWebUrl;
	/** Room for text beside the scrollbar, so nothing runs past the edge of the sidebar. */
	private static final int TEXT_WIDTH = PANEL_WIDTH - 20;
	private final WrapLabel status = new WrapLabel("", ColorScheme.LIGHT_GRAY_COLOR, TEXT_WIDTH);
	private final ItemCard itemCard;
	private final JScrollPane scroll;
	private final JPanel content = new JPanel();
	private final JButton openWeb = new JButton("Open LSX");
	private String webUrl;

	// The flip planner box. Built once and kept across the once-a-minute refreshes.
	private final JPanel planBox = new JPanel();
	private final JPanel planResults = new JPanel();
	private final JTextField cashField = new JTextField();
	private final WrapLabel coinsHint = new WrapLabel("", ColorScheme.LIGHT_GRAY_COLOR, TEXT_WIDTH);
	private final JButton planButton = new JButton("Plan");
	/** True once the user types their own amount; after that the coins we see don't overwrite it. */
	private boolean cashEdited;
	private boolean settingCash;

	@Inject
	LsxPanel(LsxPlugin plugin, ApiClient api)
	{
		super(false);
		this.plugin = plugin;
		this.defaultWebUrl = api.webUrl();
		this.webUrl = defaultWebUrl;
		setLayout(new BorderLayout());
		setBorder(new EmptyBorder(10, 10, 10, 10));
		setBackground(ColorScheme.DARK_GRAY_COLOR);

		JPanel header = new JPanel(new BorderLayout(0, 6));
		header.setOpaque(false);
		JLabel title = new JLabel("Lumbridge Stock Exchange");
		title.setFont(FontManager.getRunescapeBoldFont());
		title.setForeground(GOLD);
		header.add(title, BorderLayout.NORTH);
		header.add(status, BorderLayout.CENTER);

		JPanel buttons = new JPanel(new GridLayout(1, 2, 6, 0));
		buttons.setOpaque(false);
		JButton refresh = new JButton("Refresh");
		refresh.addActionListener(e -> plugin.refreshPanel());
		openWeb.addActionListener(e ->
		{
			if (webUrl != null)
			{
				LinkBrowser.browse(webUrl);
			}
		});
		openWeb.setEnabled(true);
		buttons.add(openWeb);
		buttons.add(refresh);
		header.add(buttons, BorderLayout.SOUTH);
		add(header, BorderLayout.NORTH);

		content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
		content.setOpaque(false);
		JPanel wrap = new ScrollableColumn();
		// The looked-up item sits above everything else and stays put when the rest refreshes each minute.
		itemCard = new ItemCard(plugin, api, TEXT_WIDTH, () -> webUrl);
		wrap.add(itemCard, BorderLayout.NORTH);
		JPanel rest = new JPanel(new BorderLayout());
		rest.setOpaque(false);
		rest.add(content, BorderLayout.NORTH);
		wrap.add(rest, BorderLayout.CENTER);
		// The header stays put and everything below it scrolls. Without this the panel asks for its full
		// content height and RuneLite grows the client window to fit it.
		scroll = new JScrollPane(wrap, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
			ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(new EmptyBorder(6, 0, 0, 0));
		scroll.setOpaque(false);
		scroll.getViewport().setOpaque(false);
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		scroll.setPreferredSize(new Dimension(0, 0)); // take whatever height is left, never more
		add(scroll, BorderLayout.CENTER);
		buildPlanBox();
		showStatus("Loading…", false);
	}

	/** Puts an item's prices and chart at the top of the sidebar. */
	void showItem(int itemId, String name, AsyncBufferedImage icon, boolean asked)
	{
		itemCard.show(itemId, name, icon, asked);
		if (asked)
		{
			SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(0));
		}
	}

	void pricesUpdated()
	{
		itemCard.pricesUpdated();
	}

	void marketChanged()
	{
		itemCard.marketChanged();
	}

	@Override
	public void onActivate()
	{
		itemCard.setActive(true);
	}

	@Override
	public void onDeactivate()
	{
		itemCard.setActive(false);
	}

	private void buildPlanBox()
	{
		planBox.setLayout(new BoxLayout(planBox, BoxLayout.Y_AXIS));
		planBox.setOpaque(false);
		planBox.setAlignmentX(LEFT_ALIGNMENT);
		planResults.setLayout(new BoxLayout(planResults, BoxLayout.Y_AXIS));
		planResults.setOpaque(false);
		planResults.setAlignmentX(LEFT_ALIGNMENT);

		JPanel input = new JPanel(new BorderLayout(6, 0));
		input.setOpaque(false);
		input.setAlignmentX(LEFT_ALIGNMENT);
		input.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
		cashField.setToolTipText("Coins to flip with, e.g. 25m or 500k");
		cashField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
		{
			private void edited()
			{
				if (!settingCash)
				{
					cashEdited = true;
				}
			}

			@Override
			public void insertUpdate(javax.swing.event.DocumentEvent e)
			{
				edited();
			}

			@Override
			public void removeUpdate(javax.swing.event.DocumentEvent e)
			{
				edited();
			}

			@Override
			public void changedUpdate(javax.swing.event.DocumentEvent e)
			{
				edited();
			}
		});
		cashField.addActionListener(e -> plan());
		planButton.addActionListener(e -> plan());
		input.add(cashField, BorderLayout.CENTER);
		input.add(planButton, BorderLayout.EAST);

		addHeading(planBox, "Plan flips");
		planBox.add(input);
		coinsHint.setBorder(new EmptyBorder(3, 0, 3, 0));
		coinsHint.setPlainText("Type how much to flip with, or open your bank so the plugin can see your coins.");
		planBox.add(coinsHint);
		planBox.add(planResults);
	}

	private void plan()
	{
		Long cash = Format.parseGp(cashField.getText());
		if (cash == null)
		{
			showPlanError("Enter an amount of coins, like 25m or 500k.");
			return;
		}
		planButton.setEnabled(false);
		planResults.removeAll();
		addNote(planResults, "Planning…");
		planResults.revalidate();
		planResults.repaint();
		plugin.planFlips(cash);
	}

	/** Coins the plugin has seen in your inventory (and bank, once opened). Fills the box unless you've typed. */
	void setKnownCoins(long coins, boolean withBank)
	{
		coinsHint.setPlainText("You have " + Format.gp(coins) + " coins in your inventory"
			+ (withBank ? " and bank." : ". Open your bank to count it too."));
		if (!cashEdited && coins > 0)
		{
			settingCash = true;
			cashField.setText(Format.gp(coins));
			settingCash = false;
		}
	}

	void showPlan(JsonObject plan, int freeSlots, boolean loggedIn)
	{
		planButton.setEnabled(true);
		planResults.removeAll();
		JsonObject s = plan.has("summary") && plan.get("summary").isJsonObject() ? plan.getAsJsonObject("summary") : new JsonObject();
		JsonArray picks = plan.has("picks") && plan.get("picks").isJsonArray() ? plan.getAsJsonArray("picks") : new JsonArray();
		if (plan.has("note") && !plan.get("note").isJsonNull())
		{
			addNote(planResults, plan.get("note").getAsString());
		}
		if (picks.size() == 0)
		{
			if (freeSlots > 0)
			{
				addNote(planResults, "Nothing worth flipping with that much right now. Try more coins or a longer time in the plugin settings.");
			}
		}
		else
		{
			Long hold = num(s, "hold_hours");
			Double buyFor = s.has("buy_for_hours") && !s.get("buy_for_hours").isJsonNull() ? s.get("buy_for_hours").getAsDouble() : null;
			addNote(planResults, freeSlots + " free slot" + (freeSlots == 1 ? "" : "s") + (loggedIn ? "" : " (not logged in: assuming all)")
				+ " · expect about +" + Format.gp(num(s, "likely_profit")) + " (up to +" + Format.gp(num(s, "expected_profit")) + ")");
			for (JsonElement el : picks)
			{
				JsonObject f = el.getAsJsonObject();
				addRow(planResults, str(f, "name"), "+" + Format.gp(num(f, "expected_profit")), UP, itemLink(f));
				String chance = f.has("fill_chance") && !f.get("fill_chance").isJsonNull()
					? " · " + Math.round(f.get("fill_chance").getAsDouble() * 100) + "% fill chance" : "";
				addNote(planResults, "Buy " + Format.full(num(f, "total_qty")) + " at " + Format.full(num(f, "buy_at"))
					+ ", sell at " + Format.full(num(f, "sell_at")) + chance);
			}
			if (buyFor != null && hold != null)
			{
				addNote(planResults, "Stop buying after about " + trimHours(buyFor) + ", then give sells up to "
					+ hold + " hours. Plans count towards your LSX track record.");
			}
		}
		planResults.revalidate();
		planResults.repaint();
	}

	void showPlanError(String err)
	{
		planButton.setEnabled(true);
		planResults.removeAll();
		planResults.add(new WrapLabel(err, DOWN, TEXT_WIDTH));
		planResults.revalidate();
		planResults.repaint();
	}

	private static String trimHours(double h)
	{
		return h < 1 ? Math.round(h * 60) + " minutes" : (h == Math.floor(h) ? String.valueOf((long) h) : String.valueOf(h)) + " hour" + (h == 1 ? "" : "s");
	}

	/** Scroll view that always fits the sidebar's width, so rows wrap instead of scrolling sideways. */
	private static final class ScrollableColumn extends JPanel implements Scrollable
	{
		ScrollableColumn()
		{
			super(new BorderLayout());
			setOpaque(false);
		}

		@Override
		public Dimension getPreferredScrollableViewportSize()
		{
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction)
		{
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction)
		{
			return Math.max(16, visible.height - 32);
		}

		@Override
		public boolean getScrollableTracksViewportWidth()
		{
			return true;
		}

		@Override
		public boolean getScrollableTracksViewportHeight()
		{
			return false;
		}
	}

	void showStatus(String text, boolean error)
	{
		status.setPlainText(text);
		status.setForeground(error ? DOWN : ColorScheme.LIGHT_GRAY_COLOR);
		if (error)
		{
			content.removeAll();
			content.revalidate();
			content.repaint();
		}
	}

	static final String HARDCORE_NOTE = "Hardcore world. Prices, slots, trades and plans below are your "
		+ "Hardcore market: a separate Grand Exchange with no GE tax, kept apart from the main game.";

	void showSignedOut(String site)
	{
		showSignedOut(site, false);
	}

	void showSignedOut(String site, boolean hardcore)
	{
		webUrl = hardcore ? site.replaceAll("/+$", "") + "/hc" : site;
		openWeb.setEnabled(true);
		showStatus((hardcore ? "Hardcore world: using Hardcore GE prices (no GE tax). " : "") + "Prices and overlays are on. To log trades and see your GE slots and alerts, sign in at "
			+ site.replaceFirst("^https?://", "") + ", create a token under Account → API tokens, and paste it in the plugin settings.", false);
		content.removeAll();
		content.revalidate();
		content.repaint();
	}

	void update(JsonObject s)
	{
		update(s, false);
	}

	void update(JsonObject s, boolean hardcore)
	{
		JsonObject user = s.getAsJsonObject("user");
		String who = user != null && user.has("display_name") ? user.get("display_name").getAsString() : "?";
		JsonObject ent = s.has("entitlements") && s.get("entitlements").isJsonObject() ? s.getAsJsonObject("entitlements") : null;
		boolean members = ent != null && ent.has("members_items") && ent.get("members_items").getAsBoolean();
		showStatus("Connected as " + who + (members ? "" : " · F2P access (members items hidden)"), false);
		webUrl = s.has("web_url") && !s.get("web_url").isJsonNull() ? s.get("web_url").getAsString() : defaultWebUrl;
		openWeb.setEnabled(true);

		content.removeAll();

		if (hardcore)
		{
			addNote(content, HARDCORE_NOTE);
		}

		content.add(planBox);

		section("Your GE slots");
		JsonArray slots = s.getAsJsonArray("slots");
		if (slots == null || slots.size() == 0)
		{
			note("No offers tracked yet. Turn on 'Report GE trades' in the plugin settings.");
		}
		else
		{
			for (JsonElement el : slots)
			{
				JsonObject o = el.getAsJsonObject();
				boolean buy = "buy".equals(str(o, "side"));
				String right = Format.gp(num(o, "filled_qty")) + "/" + Format.gp(num(o, "total_qty")) + " @ " + Format.gp(num(o, "price"));
				row((buy ? "Buy " : "Sell ") + str(o, "name"), right, buy ? UP : GOLD, itemLink(o));
			}
		}

		section("Recent trades");
		JsonArray trades = s.getAsJsonArray("recent_trades");
		if (trades == null || trades.size() == 0)
		{
			note("Nothing logged yet.");
		}
		else
		{
			for (JsonElement el : trades)
			{
				JsonObject t = el.getAsJsonObject();
				boolean buy = "buy".equals(str(t, "side"));
				row((buy ? "+" : "-") + Format.full(num(t, "qty")) + " " + str(t, "name"),
					Format.gp(num(t, "price")), buy ? UP : GOLD, itemLink(t));
			}
		}

		section("Top flips now");
		JsonArray flips = s.getAsJsonArray("top_flips");
		if (flips == null || flips.size() == 0)
		{
			note("No reliable flips right now.");
		}
		else
		{
			for (JsonElement el : flips)
			{
				JsonObject f = el.getAsJsonObject();
				row(str(f, "name"), "+" + Format.gp(num(f, "profit")) + " ea", UP, itemLink(f));
			}
		}

		section("Recent alerts");
		JsonArray alerts = s.getAsJsonArray("alerts");
		if (alerts == null || alerts.size() == 0)
		{
			note("No alerts. Create them on LSX's Alerts page.");
		}
		else
		{
			for (JsonElement el : alerts)
			{
				note(str(el.getAsJsonObject(), "message"));
			}
		}

		content.revalidate();
		content.repaint();
	}

	private String itemLink(JsonObject o)
	{
		return webUrl != null && o.has("item_id") ? webUrl + "/#/item/" + o.get("item_id").getAsInt() : null;
	}

	private void section(String name)
	{
		addHeading(content, name);
	}

	private static void addHeading(Container target, String name)
	{
		target.add(Box.createRigidArea(new Dimension(0, 10)));
		JLabel l = new JLabel(name);
		l.setFont(FontManager.getRunescapeBoldFont());
		l.setForeground(Color.WHITE);
		l.setAlignmentX(LEFT_ALIGNMENT);
		target.add(l);
		target.add(Box.createRigidArea(new Dimension(0, 4)));
	}

	private void note(String text)
	{
		addNote(content, text);
	}

	private static void addNote(Container target, String text)
	{
		JLabel l = new WrapLabel(text, ColorScheme.LIGHT_GRAY_COLOR, TEXT_WIDTH);
		l.setBorder(new EmptyBorder(2, 0, 2, 0));
		target.add(l);
	}

	private void row(String left, String right, Color rightColor, String link)
	{
		addRow(content, left, right, rightColor, link);
	}

	private static void addRow(Container target, String left, String right, Color rightColor, String link)
	{
		JPanel r = new JPanel(new BorderLayout(6, 0));
		r.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		r.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		r.setAlignmentX(LEFT_ALIGNMENT);
		r.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
		JLabel l = new JLabel(left);
		l.setFont(FontManager.getRunescapeSmallFont());
		l.setForeground(Color.WHITE);
		JLabel v = new JLabel(right, SwingConstants.RIGHT);
		v.setFont(FontManager.getRunescapeSmallFont());
		v.setForeground(rightColor);
		r.add(l, BorderLayout.CENTER);
		r.add(v, BorderLayout.EAST);
		if (link != null)
		{
			r.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			r.setToolTipText(left + ": open on LSX");   // long names are cut short in the row
			r.addMouseListener(new MouseAdapter()
			{
				@Override
				public void mouseClicked(MouseEvent e)
				{
					LinkBrowser.browse(link);
				}

				@Override
				public void mouseEntered(MouseEvent e)
				{
					r.setBackground(ColorScheme.DARK_GRAY_HOVER_COLOR);
				}

				@Override
				public void mouseExited(MouseEvent e)
				{
					r.setBackground(ColorScheme.DARKER_GRAY_COLOR);
				}
			});
		}
		target.add(r);
		target.add(Box.createRigidArea(new Dimension(0, 2)));
	}

	private static String str(JsonObject o, String k)
	{
		return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "?";
	}

	private static Long num(JsonObject o, String k)
	{
		return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : null;
	}
}
