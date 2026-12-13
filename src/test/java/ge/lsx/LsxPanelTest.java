package ge.lsx;

import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Test;

public class LsxPanelTest
{
	private static final LsxConfig CONFIG = new LsxConfig()
	{
	};

	@Test
	public void longContentScrollsInsteadOfGrowingThePanel()
	{
		ApiClient api = new ApiClient(new okhttp3.OkHttpClient(), new Gson(), CONFIG, ApiClient.LSX_URL);
		LsxPanel panel = new LsxPanel(new LsxPlugin(), api);
		int empty = panel.getPreferredSize().height;

		JsonObject s = new JsonObject();
		JsonObject user = new JsonObject();
		user.addProperty("display_name", "Tester");
		s.add("user", user);
		JsonArray slots = new JsonArray(), trades = new JsonArray(), flips = new JsonArray(), alerts = new JsonArray();
		for (int i = 0; i < 8; i++)
		{
			JsonObject o = new JsonObject();
			o.addProperty("item_id", 4151);
			o.addProperty("name", "Abyssal whip");
			o.addProperty("side", "buy");
			o.addProperty("price", 1_500_000);
			o.addProperty("total_qty", 70);
			o.addProperty("filled_qty", 10);
			o.addProperty("qty", 10);
			o.addProperty("profit", 12_000);
			o.addProperty("message", "Abyssal whip dropped below 1.4m, a long alert message that wraps over lines");
			slots.add(o);
			trades.add(o);
			flips.add(o);
			alerts.add(o);
		}
		s.add("slots", slots);
		s.add("recent_trades", trades);
		s.add("top_flips", flips);
		s.add("alerts", alerts);
		panel.update(s);

		// 32 rows plus headings would be well over 800px tall; the panel itself must not ask for that.
		int full = panel.getPreferredSize().height;
		assertTrue("panel grew to " + full + "px (was " + empty + ")", full < 250);
	}

	@Test
	public void hardcoreWorldsAreLabelled()
	{
		ApiClient api = new ApiClient(new okhttp3.OkHttpClient(), new Gson(), CONFIG, ApiClient.LSX_URL);
		LsxPanel panel = new LsxPanel(new LsxPlugin(), api);
		JsonObject s = new JsonObject();
		JsonObject user = new JsonObject();
		user.addProperty("display_name", "Tester");
		s.add("user", user);
		JsonArray slots = new JsonArray();
		JsonObject o = new JsonObject();
		o.addProperty("item_id", 4151);
		o.addProperty("name", "Abyssal whip");
		o.addProperty("side", "buy");
		slots.add(o);
		s.add("slots", slots);

		// On a Hardcore world the summary is the Hardcore market's (the plugin asks with economy=hc): label it.
		panel.update(s, true);
		String text = texts(panel);
		assertTrue(text, text.contains("Hardcore world") && text.contains("Abyssal whip"));

		panel.update(s, false);
		text = texts(panel);
		assertTrue(text, text.contains("Abyssal whip") && !text.contains("Hardcore world"));
	}

	@Test
	public void showsAPlanAndFillsInKnownCoins()
	{
		ApiClient api = new ApiClient(new okhttp3.OkHttpClient(), new Gson(), CONFIG, ApiClient.LSX_URL);
		LsxPanel panel = new LsxPanel(new LsxPlugin(), api);
		panel.update(new JsonObject());   // signed in: the plan box is part of the panel
		panel.setKnownCoins(12_500_000L, true);
		assertTrue(texts(panel).contains("12.5m coins in your inventory and bank"));

		JsonObject plan = new JsonObject();
		JsonObject summary = new JsonObject();
		summary.addProperty("likely_profit", 40_000);
		summary.addProperty("expected_profit", 90_000);
		summary.addProperty("buy_for_hours", 2.0);
		summary.addProperty("hold_hours", 4);
		plan.add("summary", summary);
		JsonArray picks = new JsonArray();
		JsonObject p = new JsonObject();
		p.addProperty("item_id", 11230);
		p.addProperty("name", "Dragon dart");
		p.addProperty("buy_at", 190);
		p.addProperty("sell_at", 200);
		p.addProperty("total_qty", 9000);
		p.addProperty("expected_profit", 90_000);
		p.addProperty("fill_chance", 0.7);
		picks.add(p);
		plan.add("picks", picks);
		panel.showPlan(plan, 3, true);
		String t = texts(panel);
		assertTrue(t, t.contains("Dragon dart"));
		assertTrue(t, t.contains("Buy 9,000 at 190, sell at 200 · 70% fill chance"));
		assertTrue(t, t.contains("3 free slots"));
		assertTrue(t, t.contains("Stop buying after about 2 hours"));
	}

	private static String texts(java.awt.Container c)
	{
		StringBuilder b = new StringBuilder();
		for (java.awt.Component k : c.getComponents())
		{
			if (k instanceof javax.swing.JLabel)
			{
				b.append(((javax.swing.JLabel) k).getText()).append('\n');
			}
			if (k instanceof java.awt.Container)
			{
				b.append(texts((java.awt.Container) k));
			}
		}
		return b.toString();
	}
}
