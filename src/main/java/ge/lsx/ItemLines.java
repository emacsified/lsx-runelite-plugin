package ge.lsx;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/** The numbers LSX shows for one item: the same lines in the in-game GE helper and the sidebar's item card. */
final class ItemLines
{
	static final Color UP = new Color(0x2FBF71);
	static final Color DOWN = new Color(0xEF5350);
	static final Color WARN = new Color(0xE0A341);

	/** A label and its value, or a sentence of its own when {@code value} is null. */
	static final class Line
	{
		final String label;
		final String value;
		final Color color;

		private Line(String label, String value, Color color)
		{
			this.label = label;
			this.value = value;
			this.color = color;
		}
	}

	private final List<Line> lines = new ArrayList<>();

	private ItemLines()
	{
	}

	/** Nullable: p (no price known), held and used (only known with an API token). */
	static List<Line> of(PriceInfo p, Holding held, LimitUse used, boolean signedIn)
	{
		ItemLines l = new ItemLines();
		if (p == null)
		{
			l.note("No recent trades", Color.WHITE);
			return l.lines;
		}
		l.add("Buy at (insta-sell)", Format.full(p.low), Color.WHITE);
		l.add("Sell at (insta-buy)", Format.full(p.high), Color.WHITE);
		l.add("Margin", Format.full(p.margin()), Color.WHITE);
		if (p.profit != null)
		{
			l.add("Profit after tax & fees", Format.full(p.profit), p.profit > 0 ? UP : DOWN);
		}
		if (p.typicalProfit != null && p.profit != null && Math.abs(p.typicalProfit - p.profit) > Math.max(1, Math.abs(p.profit) / 5))
		{
			l.add("Typical (24h)", Format.full(p.typicalProfit), p.typicalProfit > 0 ? Color.WHITE : DOWN);
		}
		if (p.roiBp != null)
		{
			l.add("ROI", Format.pct(p.roiBp), p.roiBp > 0 ? UP : Color.WHITE);
		}
		if (p.profit == null && !signedIn)
		{
			// Public prices only: profit, ROI and flip stats come with an LSX account.
			l.note("Add an LSX API token for profit and flip stats", Color.GRAY);
		}
		if (used != null)
		{
			Long left = used.left(p.limit);
			long mins = Math.max(0, (used.resetsAt - System.currentTimeMillis() / 1000) / 60);
			l.add("Buy limit left", left != null ? Format.full(left) + " / " + Format.full(p.limit.longValue()) : Format.full(used.used) + " bought",
				left != null && left == 0 ? DOWN : Color.WHITE);
			l.add("Limit resets in", mins >= 60 ? (mins / 60) + "h " + (mins % 60) + "m" : mins + "m", Color.WHITE);
		}
		else if (p.limit != null)
		{
			l.add("Buy limit / 4h", Format.full(p.limit.longValue()), Color.WHITE);
		}
		if (p.potential4h != null && p.potential4h > 0)
		{
			l.add("4h potential", Format.gp(p.potential4h), UP);
		}
		if (p.fillGrade != null)
		{
			l.add("Fill speed", fillLabel(p.fillGrade), fillColor(p.fillGrade));
		}
		if (p.consistency != null)
		{
			l.add("Margin consistency", p.consistency + "%",
				p.consistency >= 75 ? UP : p.consistency >= 45 ? Color.WHITE : DOWN);
		}
		l.add("24h volume", Format.gp(p.volume24h), Color.WHITE);
		if (p.resaleFee != null && p.resaleFee > 0)
		{
			l.add("Resale fee each", Format.full(p.resaleFee), WARN);
		}
		if (p.crowded())
		{
			l.note(p.margin() + "gp spread: offers queue at the same price and fill slowly", WARN);
		}
		if (held != null)
		{
			l.add("You hold", Format.full(held.quantity) + " @ " + Format.full(held.averageCost), Color.WHITE);
			if (held.breakEven != null)
			{
				l.add("Break-even list", Format.full(held.breakEven), p.high != null && p.high >= held.breakEven ? UP : DOWN);
			}
		}
		return l.lines;
	}

	private void add(String label, String value, Color color)
	{
		lines.add(new Line(label, value, color));
	}

	private void note(String text, Color color)
	{
		lines.add(new Line(text, null, color));
	}

	private static String fillLabel(String grade)
	{
		return grade.isEmpty() ? grade : Character.toUpperCase(grade.charAt(0)) + grade.substring(1);
	}

	private static Color fillColor(String grade)
	{
		switch (grade)
		{
			case "instant":
			case "quick":
				return UP;
			case "steady":
				return Color.WHITE;
			default:
				return DOWN;
		}
	}
}
