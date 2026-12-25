package ge.lsx;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.widgets.Widget;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.junit.Test;

public class ItemLookupTest
{
	/** Records chart requests instead of sending them. */
	private static final class FakeApi extends ApiClient
	{
		final List<String> asked = new ArrayList<>();
		final List<Consumer<PriceHistory>> replies = new ArrayList<>();

		FakeApi(String token)
		{
			super(new OkHttpClient(), new Gson(), config(token), ApiClient.LSX_URL);
		}

		@Override
		void fetchChart(int itemId, String range, Consumer<PriceHistory> onOk, Consumer<String> onError)
		{
			asked.add(itemId + ":" + range);
			replies.add(onOk);
		}
	}

	private static LsxConfig config(String token)
	{
		return new LsxConfig()
		{
			@Override
			public String apiToken()
			{
				return token;
			}
		};
	}

	@Test
	public void followingTheGeWithoutATokenAsksLsxNothingAboutTheItem()
	{
		FakeApi api = new FakeApi("");
		LsxPanel panel = new LsxPanel(new LsxPlugin(), api);
		panel.onActivate();
		panel.showItem(4151, "Abyssal whip", null, false);
		panel.pricesUpdated();
		assertEquals(Arrays.asList(), api.asked);

		// Picking Check price is asking.
		panel.showItem(4151, "Abyssal whip", null, true);
		assertEquals(Arrays.asList("4151:24h"), api.asked);

		// That was for the whip only.
		panel.showItem(11802, "Armadyl godsword", null, false);
		assertEquals(Arrays.asList("4151:24h"), api.asked);
	}

	@Test
	public void withATokenTheChartFollowsButOnlyWhileTheSidebarIsOpen()
	{
		FakeApi api = new FakeApi("get_x");
		LsxPanel panel = new LsxPanel(new LsxPlugin(), api);
		panel.showItem(4151, "Abyssal whip", null, false);
		assertEquals(Arrays.asList(), api.asked);
		panel.onActivate();
		assertEquals(Arrays.asList("4151:24h"), api.asked);
	}

	@Test
	public void lateChartForAnotherItemIsDropped() throws Exception
	{
		FakeApi api = new FakeApi("get_x");
		LsxPanel panel = new LsxPanel(new LsxPlugin(), api);
		panel.onActivate();
		panel.showItem(1, "First", null, true);
		panel.showItem(2, "Second", null, true);
		api.replies.get(1).accept(history(200));
		api.replies.get(0).accept(history(100));
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(Double.valueOf(200), find(panel, PriceChart.class).selected().high);
	}

	@Test
	public void chartRequestsNeverCarryTheToken()
	{
		ApiClient api = new ApiClient(new OkHttpClient(), new Gson(), config("get_secret"), ApiClient.LSX_URL);
		Request r = api.chartRequest(4151, "7d");
		assertNull(r.header("Authorization"));
		assertEquals("https://lsx.ge/api/items/4151/chart?range=7d", r.url().toString());
		api.setHardcore(true);
		assertEquals("https://lsx.ge/api/items/4151/chart?range=7d&economy=hc", api.chartRequest(4151, "7d").url().toString());
	}

	@Test
	public void parsesHistoryAndPicksThePointUnderTheMouse()
	{
		PriceHistory h = PriceHistory.parse(new Gson().fromJson("{\"candles\":["
			+ "{\"time\":100,\"avg_high\":12.5,\"avg_low\":null},"
			+ "{\"time\":200,\"buy_vol\":0,\"sell_vol\":0,\"empty\":true},"
			+ "{\"time\":300,\"avg_high\":14,\"avg_low\":10}]}", JsonObject.class));
		assertEquals(2, h.points.size());
		assertNull(h.points.get(0).low);

		PriceChart c = new PriceChart();
		c.setSize(200, 160);
		c.setHistory(h, true);
		assertEquals(300, c.selected().time);   // the latest until you hover
		c.hoverAt(10);
		assertEquals(100, c.selected().time);
		c.hoverAt(190);
		assertEquals(300, c.selected().time);
		assertEquals(0, PriceHistory.parse(new JsonObject()).points.size());
	}

	@Test
	public void findsTheItemAMenuEntryIsAbout()
	{
		assertEquals(4151, LsxPlugin.itemOf(entry(MenuAction.CC_OP, 1, 4151, null)));
		assertEquals(995, LsxPlugin.itemOf(entry(MenuAction.GROUND_ITEM_THIRD_OPTION, 995, -1, null)));
		assertEquals(0, LsxPlugin.itemOf(entry(MenuAction.WALK, 7, -1, null)));
		Widget held = widget(387 << 16 | 18, -1, widget(0, 4151, null));
		assertEquals(4151, LsxPlugin.itemOf(entry(MenuAction.CC_OP, 1, -1, held)));
		Widget emptySlot = widget(387 << 16 | 18, -1, null);
		assertEquals(0, LsxPlugin.itemOf(entry(MenuAction.CC_OP, 1, -1, emptySlot)));
	}

	@Test
	public void nothingIsWiderThanTheSidebar()
	{
		LsxPanel panel = fullPanel(new FakeApi("get_x"));
		layOut(panel, 700);
		checkWidths(panel, 0);
	}

	/** A panel with long names, big numbers and long messages in every section. */
	static LsxPanel fullPanel(ApiClient api)
	{
		LsxPanel panel = new LsxPanel(new LsxPlugin(), api);
		JsonObject s = new JsonObject();
		JsonObject user = new JsonObject();
		user.addProperty("display_name", "A rather long display name here");
		s.add("user", user);
		JsonArray rows = new JsonArray();
		for (int i = 0; i < 4; i++)
		{
			JsonObject o = new JsonObject();
			o.addProperty("item_id", 4151);
			o.addProperty("name", "Super combat potion(4) and a long name");
			o.addProperty("side", "buy");
			o.addProperty("price", 1_534_567_890);
			o.addProperty("total_qty", 30_000);
			o.addProperty("filled_qty", 25_000);
			o.addProperty("qty", 25_000);
			o.addProperty("profit", 12_345_678);
			o.addProperty("message", "Super combat potion(4) dropped below 12,345,678 gp: now 11,999,999, down 8.2% in the last hour");
			rows.add(o);
		}
		for (String k : new String[]{"slots", "recent_trades", "top_flips", "alerts"})
		{
			s.add(k, rows);
		}
		panel.update(s, true);
		panel.setKnownCoins(2_147_483_647L, true);
		panel.onActivate();
		panel.showItem(4151, "Super combat potion(4) and a long name", null, true);
		return panel;
	}

	private static void checkWidths(Container c, int left)
	{
		for (Component k : c.getComponents())
		{
			if (!k.isVisible())
			{
				continue;
			}
			int x = left + k.getX();
			String what = k.getClass().getSimpleName() + (k instanceof JLabel ? " " + ((JLabel) k).getText() : "");
			assertTrue(what + " ends at " + (x + k.getWidth()), x + k.getWidth() <= 242);
			if (k instanceof JLabel && String.valueOf(((JLabel) k).getText()).startsWith("<html>"))
			{
				assertTrue(what + " needs " + k.getPreferredSize().width + ", has " + k.getWidth(),
					k.getPreferredSize().width <= k.getWidth() && k.getPreferredSize().height <= k.getHeight());
			}
			if (k instanceof Container)
			{
				checkWidths((Container) k, x);
			}
		}
	}

	/** Lays out without a window: twice, since the scrollbar only takes its space once the height is known. */
	static void layOut(Container panel, int height)
	{
		panel.setSize(panel.getPreferredSize().width, height);
		for (int i = 0; i < 3; i++)
		{
			layOutTree(panel);
		}
	}

	private static void layOutTree(Container c)
	{
		c.doLayout();
		for (Component k : c.getComponents())
		{
			if (k instanceof Container)
			{
				layOutTree((Container) k);
			}
		}
	}

	private static PriceHistory history(double price)
	{
		return new PriceHistory(Arrays.asList(new PriceHistory.Point(1, price, price), new PriceHistory.Point(2, price, price)));
	}

	private static <T> T find(Container c, Class<T> type)
	{
		for (Component k : c.getComponents())
		{
			T hit = type.isInstance(k) ? type.cast(k) : k instanceof Container ? find((Container) k, type) : null;
			if (hit != null)
			{
				return hit;
			}
		}
		return null;
	}

	private static MenuEntry entry(MenuAction type, int identifier, int itemId, Widget widget)
	{
		return fake(MenuEntry.class, "getType", type, "getIdentifier", identifier, "getItemId", itemId, "getWidget", widget);
	}

	private static Widget widget(int id, int itemId, Widget child)
	{
		return fake(Widget.class, "getId", id, "getItemId", itemId, "getChild", child);
	}

	private static <T> T fake(Class<T> type, Object... answers)
	{
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, args) ->
		{
			for (int i = 0; i < answers.length; i += 2)
			{
				if (m.getName().equals(answers[i]))
				{
					return answers[i + 1];
				}
			}
			throw new UnsupportedOperationException(m.getName());
		}));
	}
}
