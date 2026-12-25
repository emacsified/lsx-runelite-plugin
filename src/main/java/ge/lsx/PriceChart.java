package ge.lsx;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import javax.swing.JComponent;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * A small price chart: instant-buy and instant-sell over time. Hovering picks out a point and shows its time and
 * prices along the top; otherwise the top shows the latest ones.
 */
class PriceChart extends JComponent
{
	private static final Color GRID = new Color(255, 255, 255, 22);
	private static final int HEAD = 34;   // two lines of text above the plot
	private static final int FOOT = 16;   // start and end times
	private static final int PAD = 6;

	private PriceHistory history;
	private String message = "";
	private boolean shortRange = true;
	private int hover = -1;

	PriceChart()
	{
		setFont(FontManager.getRunescapeSmallFont());
		setPreferredSize(new Dimension(0, 160));
		setMaximumSize(new Dimension(Integer.MAX_VALUE, 160));
		setAlignmentX(LEFT_ALIGNMENT);
		MouseAdapter mouse = new MouseAdapter()
		{
			@Override
			public void mouseMoved(MouseEvent e)
			{
				hoverAt(e.getX());
			}

			@Override
			public void mouseDragged(MouseEvent e)
			{
				hoverAt(e.getX());
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				hover = -1;
				repaint();
			}
		};
		addMouseListener(mouse);
		addMouseMotionListener(mouse);
	}

	/** Shows a line of text instead of a chart, e.g. while loading. */
	void setMessage(String text)
	{
		history = null;
		message = text;
		hover = -1;
		repaint();
	}

	/** {@code shortRange}: a day or less, so times matter more than dates. */
	void setHistory(PriceHistory h, boolean shortRange)
	{
		if (h.points.size() < 2)
		{
			setMessage("Not enough trades to chart");
			return;
		}
		history = h;
		this.shortRange = shortRange;
		hover = -1;
		repaint();
	}

	/** Picks the point nearest to this x position. */
	void hoverAt(int x)
	{
		if (history == null)
		{
			return;
		}
		int best = 0;
		for (int i = 1; i < history.points.size(); i++)
		{
			if (Math.abs(x(i) - x) < Math.abs(x(best) - x))
			{
				best = i;
			}
		}
		if (best != hover)
		{
			hover = best;
			repaint();
		}
	}

	/** The point described at the top: the hovered one, or the latest. */
	PriceHistory.Point selected()
	{
		if (history == null)
		{
			return null;
		}
		return history.points.get(hover >= 0 ? hover : history.points.size() - 1);
	}

	private double x(int i)
	{
		List<PriceHistory.Point> p = history.points;
		long from = p.get(0).time, span = Math.max(1, p.get(p.size() - 1).time - from);
		return PAD + (getWidth() - 2.0 * PAD) * (p.get(i).time - from) / span;
	}

	@Override
	protected void paintComponent(Graphics graphics)
	{
		Graphics2D g = (Graphics2D) graphics.create();
		int w = getWidth(), h = getHeight();
		g.setColor(ColorScheme.DARKER_GRAY_COLOR);
		g.fillRect(0, 0, w, h);
		g.setFont(getFont());
		FontMetrics fm = g.getFontMetrics();
		if (history == null)
		{
			g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
			g.drawString(message, Math.max(PAD, (w - fm.stringWidth(message)) / 2), h / 2);
			g.dispose();
			return;
		}

		List<PriceHistory.Point> pts = history.points;
		double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
		for (PriceHistory.Point p : pts)
		{
			for (Double v : new Double[]{p.high, p.low})
			{
				if (v != null)
				{
					min = Math.min(min, v);
					max = Math.max(max, v);
				}
			}
		}
		if (max - min < 1)
		{
			min -= 1;
			max += 1;
		}
		double lo = min, hi = max;
		int top = HEAD + fm.getAscent(), bottom = h - FOOT - 4;
		Function<Double, Double> y = v -> bottom - (v - lo) / (hi - lo) * (bottom - top);

		g.setColor(GRID);
		for (int i = 0; i < 3; i++)
		{
			int gy = top + (bottom - top) * i / 2;
			g.drawLine(PAD, gy, w - PAD, gy);
		}

		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		g.setStroke(new BasicStroke(1.3f));
		g.setColor(ItemLines.DOWN);
		g.draw(path(p -> p.low, y));
		g.setColor(ItemLines.UP);
		g.draw(path(p -> p.high, y));

		PriceHistory.Point sel = selected();
		if (hover >= 0)
		{
			double hx = x(hover);
			g.setStroke(new BasicStroke(1f));
			g.setColor(new Color(255, 255, 255, 90));
			g.drawLine((int) hx, top, (int) hx, bottom);
			dot(g, hx, sel.low, y, ItemLines.DOWN);
			dot(g, hx, sel.high, y, ItemLines.UP);
		}
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);

		// Top of the scale sits above its grid line, bottom below it, so neither covers the prices.
		g.setColor(ColorScheme.LIGHT_GRAY_COLOR);
		String hiText = Format.gp(Math.round(hi)), loText = Format.gp(Math.round(lo));
		g.drawString(hiText, w - PAD - fm.stringWidth(hiText), top - 2);
		g.drawString(loText, w - PAD - fm.stringWidth(loText), h - 4);
		g.drawString(time(pts.get(0).time, !shortRange), PAD, h - 4);

		g.drawString((hover >= 0 ? "" : "Latest: ") + time(sel.time, true), PAD, fm.getAscent() + 2);
		int tx = PAD, ty = 2 * fm.getAscent() + 5;
		tx = label(g, "Insta-buy ", ColorScheme.LIGHT_GRAY_COLOR, tx, ty);
		tx = label(g, gp(sel.high) + "  ", ItemLines.UP, tx, ty);
		tx = label(g, "sell ", ColorScheme.LIGHT_GRAY_COLOR, tx, ty);
		label(g, gp(sel.low), ItemLines.DOWN, tx, ty);
		g.dispose();
	}

	private static String gp(Double v)
	{
		return Format.gp(v == null ? null : Math.round(v));
	}

	private static int label(Graphics2D g, String text, Color color, int x, int y)
	{
		g.setColor(color);
		g.drawString(text, x, y);
		return x + g.getFontMetrics().stringWidth(text);
	}

	private static void dot(Graphics2D g, double x, Double v, Function<Double, Double> y, Color color)
	{
		if (v != null)
		{
			g.setColor(color);
			g.fill(new Ellipse2D.Double(x - 2.5, y.apply(v) - 2.5, 5, 5));
		}
	}

	private Path2D path(Function<PriceHistory.Point, Double> value, Function<Double, Double> y)
	{
		Path2D line = new Path2D.Double();
		boolean started = false;
		for (int i = 0; i < history.points.size(); i++)
		{
			Double v = value.apply(history.points.get(i));
			if (v == null)
			{
				continue;   // nobody traded on this side in this step: join the points around it
			}
			if (started)
			{
				line.lineTo(x(i), y.apply(v));
			}
			else
			{
				line.moveTo(x(i), y.apply(v));
				started = true;
			}
		}
		return line;
	}

	/** Local time. */
	private String time(long seconds, boolean date)
	{
		String pattern = !date ? "HH:mm" : shortRange ? "d MMM HH:mm" : "d MMM yyyy";
		return DateTimeFormatter.ofPattern(pattern, Locale.UK).withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(seconds));
	}
}
