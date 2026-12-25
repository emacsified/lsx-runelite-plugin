package ge.lsx;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Talks to the user's own LSX API. All calls are asynchronous (OkHttp threads); callers
 * must hop to the client thread / EDT themselves before touching game state or Swing.
 */
@Slf4j
@Singleton
public class ApiClient
{
	private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

	/** The LSX service this plugin talks to. */
	static final String LSX_URL = "https://lsx.ge";
	/**
	 * Developer override, never shown in the UI: run a dev client with -Dlsx.apiUrl=http://127.0.0.1:8077
	 * to test against a local server.
	 */
	static final String DEV_OVERRIDE_PROPERTY = "lsx.apiUrl";

	private final OkHttpClient http;
	private final Gson gson;
	private final LsxConfig config;
	private final HttpUrl base;

	private volatile String pricesEtag;
	/** On a Hardcore world: prices come from LSX's Hardcore market, a separate Grand Exchange with no GE tax. */
	private volatile boolean hardcore;
	private volatile String lastError;

	@Inject
	ApiClient(OkHttpClient http, Gson gson, LsxConfig config)
	{
		this(http, gson, config, System.getProperty(DEV_OVERRIDE_PROPERTY, LSX_URL));
	}

	ApiClient(OkHttpClient http, Gson gson, LsxConfig config, String baseUrl)
	{
		this.http = http;
		this.gson = gson;
		this.config = config;
		HttpUrl parsed = parseBase(baseUrl);
		this.base = parsed != null ? parsed : HttpUrl.parse(LSX_URL);
	}

	static HttpUrl parseBase(String raw)
	{
		String s = raw == null ? "" : raw.trim();
		if (s.isEmpty())
		{
			return null;
		}
		if (!s.startsWith("http://") && !s.startsWith("https://"))
		{
			s = "https://" + s;
		}
		return HttpUrl.parse(s.replaceAll("/+$", ""));
	}

	HttpUrl base()
	{
		return base;
	}

	/** The LSX website, for "open in browser" links. */
	String webUrl()
	{
		return base.toString().replaceAll("/+$", "");
	}

	boolean configured()
	{
		return base != null;
	}

	boolean hasToken()
	{
		return config.apiToken() != null && !config.apiToken().trim().isEmpty();
	}

	String lastError()
	{
		return lastError;
	}

	void resetPricesCache()
	{
		pricesEtag = null;
	}

	boolean hardcore()
	{
		return hardcore;
	}

	/** Switches between main game and Hardcore world prices. Returns true if it changed. */
	boolean setHardcore(boolean hc)
	{
		if (hc == hardcore)
		{
			return false;
		}
		hardcore = hc;
		pricesEtag = null;
		return true;
	}

	static String pricesPath(boolean hardcore)
	{
		return inMarket("/api/plugin/prices", hardcore);
	}

	/** A path for the market you're in: Hardcore worlds add economy=hc (their own prices, trades and slots). */
	static String inMarket(String path, boolean hardcore)
	{
		return hardcore ? path + (path.contains("?") ? "&" : "?") + "economy=hc" : path;
	}

	String inMarket(String path)
	{
		return inMarket(path, hardcore);
	}

	HttpUrl url(String path)
	{
		// HttpUrl renders a bare host with a trailing "/", so trim it before appending "/api/..."
		String base = base().toString().replaceAll("/+$", "");
		return HttpUrl.parse(base + path);
	}

	private Request.Builder request(String path)
	{
		Request.Builder b = new Request.Builder().url(url(path)).header("Accept", "application/json");
		if (hasToken())
		{
			b.header("Authorization", "Bearer " + config.apiToken().trim());
		}
		return b;
	}

	void get(String path, Consumer<JsonObject> onOk, Consumer<String> onError)
	{
		if (!configured())
		{
			onError.accept("LSX address is invalid");
			return;
		}
		enqueue(request(path).get().build(), onOk, onError);
	}

	void post(String path, Object body, Consumer<JsonObject> onOk, Consumer<String> onError)
	{
		if (!configured())
		{
			onError.accept("LSX address is invalid");
			return;
		}
		RequestBody rb = RequestBody.create(JSON, gson.toJson(body));
		enqueue(request(path).post(rb).build(), onOk, onError);
	}

	/**
	 * An item's price history for the sidebar chart. Deliberately sent without the API token, so looking an item up
	 * isn't tied to anyone's account; price history is public.
	 */
	void fetchChart(int itemId, String range, Consumer<PriceHistory> onOk, Consumer<String> onError)
	{
		if (!configured())
		{
			onError.accept("LSX address is invalid");
			return;
		}
		enqueue(chartRequest(itemId, range), root -> onOk.accept(PriceHistory.parse(root)), onError);
	}

	Request chartRequest(int itemId, String range)
	{
		return new Request.Builder().url(url(inMarket("/api/items/" + itemId + "/chart?range=" + range)))
			.header("Accept", "application/json").get().build();
	}

	private void enqueue(Request req, Consumer<JsonObject> onOk, Consumer<String> onError)
	{
		http.newCall(req).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				lastError = "Can't reach LSX: " + e.getMessage();
				log.debug("LSX request failed: {}", req.url(), e);
				onError.accept(lastError);
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				try (ResponseBody body = response.body())
				{
					String text = body == null ? "" : body.string();
					if (!response.isSuccessful())
					{
						lastError = describe(response.code(), text);
						onError.accept(lastError);
						return;
					}
					lastError = null;
					onOk.accept(text.isEmpty() ? new JsonObject() : gson.fromJson(text, JsonObject.class));
				}
				catch (Exception e)
				{
					lastError = "Bad response from LSX";
					log.debug("LSX bad response from {}", req.url(), e);
					onError.accept(lastError);
				}
			}
		});
	}

	private String describe(int code, String body)
	{
		switch (code)
		{
			case 401:
				return hasToken() ? "API token rejected (revoked or wrong?)" : "This needs an API token";
			case 403:
				return "Not allowed by LSX";
			case 404:
				return "Endpoint not found: is the API URL right?";
			default:
				return "LSX error " + code;
		}
	}

	/**
	 * Fetches the compact price snapshot. Uses ETags so an unchanged snapshot costs a 304.
	 * onOk receives null when nothing changed.
	 */
	void fetchPrices(Consumer<Map<Integer, PriceInfo>> onOk, Consumer<String> onError)
	{
		if (!configured())
		{
			onError.accept("LSX address is invalid");
			return;
		}
		Request.Builder b = request(pricesPath(hardcore)).get();
		String etag = pricesEtag;
		if (etag != null)
		{
			b.header("If-None-Match", etag);
		}
		http.newCall(b.build()).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				lastError = "Can't reach LSX: " + e.getMessage();
				onError.accept(lastError);
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				try (ResponseBody body = response.body())
				{
					if (response.code() == 304)
					{
						onOk.accept(null);
						return;
					}
					if (!response.isSuccessful() || body == null)
					{
						lastError = describe(response.code(), "");
						onError.accept(lastError);
						return;
					}
					JsonObject root = gson.fromJson(body.string(), JsonObject.class);
					onOk.accept(parsePrices(root));
					pricesEtag = response.header("ETag");
					lastError = null;
				}
				catch (Exception e)
				{
					lastError = "Bad price data from LSX";
					log.debug("LSX price parse failed", e);
					onError.accept(lastError);
				}
			}
		});
	}

	static Map<Integer, PriceInfo> parsePrices(JsonObject root)
	{
		JsonArray items = root.getAsJsonArray("items");
		if (items == null)
		{
			return Collections.emptyMap();
		}
		Map<Integer, PriceInfo> out = new HashMap<>(items.size() * 2);
		for (JsonElement el : items)
		{
			JsonArray r = el.getAsJsonArray();
			// [id, high, low, profit, roi_bp, limit, consistency, vol_24h, highalch, members,
			//  fill_grade, potential_4h, typical_profit, resale_fee, tax_exempt]; later fields may be absent
			int id = r.get(0).getAsInt();
			Boolean exempt = asBool(r, 14);
			out.put(id, new PriceInfo(id, asLong(r, 1), asLong(r, 2), asLong(r, 3), asInt(r, 4),
				asInt(r, 5), asInt(r, 6), asLong(r, 7), asBool(r, 9), asString(r, 10), asLong(r, 11),
				asLong(r, 12), asLong(r, 13), exempt != null && exempt));
		}
		return out;
	}

	private static Long asLong(JsonArray a, int i)
	{
		return i < a.size() && !a.get(i).isJsonNull() ? a.get(i).getAsLong() : null;
	}

	private static Boolean asBool(JsonArray a, int i)
	{
		return i < a.size() && !a.get(i).isJsonNull() ? a.get(i).getAsBoolean() : null;
	}

	private static String asString(JsonArray a, int i)
	{
		return i < a.size() && !a.get(i).isJsonNull() ? a.get(i).getAsString() : null;
	}

	/** Holdings from the /api/plugin/summary response, keyed by item id. */
	static Map<Integer, Holding> parseHoldings(JsonObject summary)
	{
		JsonArray arr = summary.has("holdings") && summary.get("holdings").isJsonArray() ? summary.getAsJsonArray("holdings") : null;
		if (arr == null)
		{
			return Collections.emptyMap();
		}
		Map<Integer, Holding> out = new HashMap<>();
		for (JsonElement el : arr)
		{
			JsonObject h = el.getAsJsonObject();
			int id = h.get("item_id").getAsInt();
			Long be = h.has("break_even") && !h.get("break_even").isJsonNull() ? h.get("break_even").getAsLong() : null;
			out.put(id, new Holding(id, h.get("open_qty").getAsLong(), h.get("avg_cost").getAsLong(), be));
		}
		return out;
	}

	/** Buy limits used in open 4-hour windows, from the /api/plugin/summary response, keyed by item id. */
	static Map<Integer, LimitUse> parseLimits(JsonObject summary)
	{
		JsonArray arr = summary.has("limits") && summary.get("limits").isJsonArray() ? summary.getAsJsonArray("limits") : null;
		if (arr == null)
		{
			return Collections.emptyMap();
		}
		Map<Integer, LimitUse> out = new HashMap<>();
		for (JsonElement el : arr)
		{
			JsonObject l = el.getAsJsonObject();
			int id = l.get("item_id").getAsInt();
			out.put(id, new LimitUse(id, l.get("used").getAsLong(), l.get("resets_at").getAsLong()));
		}
		return out;
	}

	/** Whether the account may see members items (from the summary's entitlements). */
	static boolean membersAccess(JsonObject summary)
	{
		JsonObject e = summary.has("entitlements") && summary.get("entitlements").isJsonObject() ? summary.getAsJsonObject("entitlements") : null;
		return e != null && e.has("members_items") && e.get("members_items").getAsBoolean();
	}

	private static Integer asInt(JsonArray a, int i)
	{
		return i < a.size() && !a.get(i).isJsonNull() ? a.get(i).getAsInt() : null;
	}
}
