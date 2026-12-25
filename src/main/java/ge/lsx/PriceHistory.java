package ge.lsx;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** An item's price over time, from LSX's public chart data. Points are oldest first. */
final class PriceHistory
{
	static final class Point
	{
		final long time;     // unix seconds
		final Double high;   // average instant-buy price, null if nobody instant-bought in this step
		final Double low;    // average instant-sell price, null if nobody instant-sold

		Point(long time, Double high, Double low)
		{
			this.time = time;
			this.high = high;
			this.low = low;
		}
	}

	final List<Point> points;

	PriceHistory(List<Point> points)
	{
		this.points = Collections.unmodifiableList(points);
	}

	static PriceHistory parse(JsonObject root)
	{
		List<Point> out = new ArrayList<>();
		if (root.has("candles") && root.get("candles").isJsonArray())
		{
			JsonArray candles = root.getAsJsonArray("candles");
			for (JsonElement el : candles)
			{
				JsonObject c = el.getAsJsonObject();
				Double high = number(c, "avg_high"), low = number(c, "avg_low");
				if (high != null || low != null)
				{
					out.add(new Point(c.get("time").getAsLong(), high, low));
				}
			}
		}
		return new PriceHistory(out);
	}

	private static Double number(JsonObject o, String k)
	{
		return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsDouble() : null;
	}
}
