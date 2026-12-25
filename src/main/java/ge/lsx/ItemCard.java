package ge.lsx;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Insets;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.util.AsyncBufferedImage;
import net.runelite.client.util.LinkBrowser;

/**
 * One item in the sidebar: the GE helper's numbers and a price chart. Prices come from the list the plugin already
 * has. The chart is the only thing that asks LSX about a particular item, and it's fetched without the API token.
 * Everything here runs on the Swing thread.
 */
class ItemCard extends JPanel
{
	/** Button text -> the chart range LSX calls it. */
	private static final Map<String, String> RANGES = new LinkedHashMap<>();
	private static final long CHART_FRESH_MS = 5 * 60_000;

	static
	{
		RANGES.put("Day", "24h");
		RANGES.put("Week", "7d");
		RANGES.put("Month", "30d");
		RANGES.put("Year", "1y");
	}

	private final LsxPlugin plugin;
	private final ApiClient api;
	private final int textWidth;
	private final JLabel name = new JLabel();
	private final JPanel lines = new JPanel();
	private final PriceChart chart = new PriceChart();
	private final JButton loadChart = button("Show price chart");
	private final JPanel ranges = new JPanel(new GridLayout(1, 0, 2, 0));

	private int itemId = -1;
	private String range = "24h";
	/** Whether the chart may be fetched: you asked for this item, or you've linked your account. */
	private boolean chartWanted;
	private boolean active;
	private long chartLoadedAt;
	/** Counts chart requests, so a slow answer for an item you've moved on from is dropped. */
	private int request;

	ItemCard(LsxPlugin plugin, ApiClient api, int textWidth, java.util.function.Supplier<String> webUrl)
	{
		this.plugin = plugin;
		this.api = api;
		this.textWidth = textWidth;
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setOpaque(false);
		setBorder(new EmptyBorder(4, 0, 6, 0));

		name.setFont(FontManager.getRunescapeBoldFont());
		name.setForeground(new Color(0xE0B341));
		name.setIconTextGap(6);
		JButton close = button("×");
		close.setToolTipText("Close");
		close.addActionListener(e -> clear());
		JPanel head = new JPanel(new BorderLayout(4, 0));
		head.setOpaque(false);
		head.setAlignmentX(LEFT_ALIGNMENT);
		head.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
		head.add(name, BorderLayout.CENTER);
		head.add(close, BorderLayout.EAST);
		add(head);

		lines.setLayout(new BoxLayout(lines, BoxLayout.Y_AXIS));
		lines.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		lines.setBorder(new EmptyBorder(4, 6, 4, 6));
		lines.setAlignmentX(LEFT_ALIGNMENT);
		add(lines);
		add(Box.createRigidArea(new Dimension(0, 4)));

		ranges.setOpaque(false);
		ranges.setAlignmentX(LEFT_ALIGNMENT);
		ranges.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
		RANGES.forEach((label, r) ->
		{
			JButton b = button(label);
			b.putClientProperty("range", r);
			b.addActionListener(e -> setRange(r));
			ranges.add(b);
		});
		add(ranges);
		add(Box.createRigidArea(new Dimension(0, 2)));
		add(chart);

		loadChart.setAlignmentX(LEFT_ALIGNMENT);
		loadChart.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
		loadChart.setToolTipText("Asks lsx.ge for this item's price history");
		loadChart.addActionListener(e ->
		{
			chartWanted = true;
			fetchChart();
		});
		add(loadChart);
		add(Box.createRigidArea(new Dimension(0, 4)));

		JButton open = button("Open on LSX");
		open.setAlignmentX(LEFT_ALIGNMENT);
		open.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
		open.addActionListener(e -> LinkBrowser.browse(webUrl.get() + "/#/item/" + itemId));
		add(open);
		setVisible(false);
	}

	/**
	 * Shows an item. {@code asked}: you picked it yourself with Check price, so its chart loads too. When the sidebar
	 * is only following the GE, the chart loads by itself with an API token and otherwise waits for a click.
	 */
	void show(int id, String itemName, AsyncBufferedImage icon, boolean asked)
	{
		boolean changed = id != itemId;
		if (changed)
		{
			chartWanted = false;
			itemId = id;
			name.setText(itemName);
			name.setToolTipText(itemName);
			name.setIcon(null);
			if (icon != null)
			{
				icon.addTo(name);
			}
		}
		chartWanted |= asked || api.hasToken();
		setVisible(true);
		refreshLines();
		if (changed || chartLoadedAt == 0)
		{
			fetchChart();
		}
	}

	void clear()
	{
		itemId = -1;
		request++;
		setVisible(false);
	}

	/** The sidebar was opened or closed. Charts aren't fetched while nobody can see them. */
	void setActive(boolean on)
	{
		active = on;
		refreshChart();
	}

	/** New prices arrived (once a minute). */
	void pricesUpdated()
	{
		if (itemId > 0)
		{
			refreshLines();
			refreshChart();
		}
	}

	/** Moved between the main game and a Hardcore world: same item, different Grand Exchange. */
	void marketChanged()
	{
		if (itemId > 0)
		{
			refreshLines();
			fetchChart();
		}
	}

	private void setRange(String r)
	{
		range = r;
		fetchChart();
	}

	private void refreshChart()
	{
		if (System.currentTimeMillis() - chartLoadedAt > CHART_FRESH_MS)
		{
			fetchChart(chartLoadedAt > 0);
		}
	}

	private void refreshLines()
	{
		lines.removeAll();
		for (ItemLines.Line l : ItemLines.of(plugin.price(itemId), plugin.holding(itemId), plugin.limitUse(itemId), api.hasToken()))
		{
			if (l.value == null)
			{
				lines.add(new WrapLabel(l.label, l.color, textWidth - 12));
				continue;
			}
			JPanel row = new JPanel(new BorderLayout(6, 0));
			row.setOpaque(false);
			row.setAlignmentX(LEFT_ALIGNMENT);
			row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 18));
			JLabel left = new JLabel(l.label);
			left.setFont(FontManager.getRunescapeSmallFont());
			left.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
			JLabel right = new JLabel(l.value, SwingConstants.RIGHT);
			right.setFont(FontManager.getRunescapeSmallFont());
			right.setForeground(l.color);
			row.add(left, BorderLayout.CENTER);
			row.add(right, BorderLayout.EAST);
			lines.add(row);
		}
		lines.revalidate();
		lines.repaint();
	}

	private void fetchChart()
	{
		fetchChart(false);
	}

	/** {@code quiet}: updating the chart already on show, so leave it there until the new one arrives. */
	private void fetchChart(boolean quiet)
	{
		int mine = ++request;
		if (!quiet)
		{
			chartLoadedAt = 0;
		}
		chart.setVisible(chartWanted);
		ranges.setVisible(chartWanted);
		loadChart.setVisible(!chartWanted);
		for (java.awt.Component c : ranges.getComponents())
		{
			boolean on = range.equals(((JButton) c).getClientProperty("range"));
			c.setForeground(on ? Color.WHITE : ColorScheme.LIGHT_GRAY_COLOR);
			c.setBackground(on ? ColorScheme.MEDIUM_GRAY_COLOR : ColorScheme.DARKER_GRAY_COLOR);
		}
		if (itemId <= 0 || !chartWanted || !active)
		{
			return;
		}
		if (!quiet)
		{
			chart.setMessage("Loading…");
		}
		String r = range;
		api.fetchChart(itemId, r,
			h -> SwingUtilities.invokeLater(() ->
			{
				if (mine == request)
				{
					chartLoadedAt = System.currentTimeMillis();
					chart.setHistory(h, "24h".equals(r));
				}
			}),
			err -> SwingUtilities.invokeLater(() ->
			{
				if (mine == request && !quiet)
				{
					chart.setMessage("Couldn't load the chart");   // tried again with the next price update
				}
			}));
	}

	private static JButton button(String text)
	{
		JButton b = new JButton(text);
		b.setFont(FontManager.getRunescapeSmallFont());
		b.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		b.setBackground(ColorScheme.DARKER_GRAY_COLOR);
		b.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
		b.setMargin(new Insets(0, 0, 0, 0));
		b.setFocusPainted(false);
		b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		return b;
	}
}
