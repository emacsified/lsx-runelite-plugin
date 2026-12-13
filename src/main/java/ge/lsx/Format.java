package ge.lsx;

import java.text.NumberFormat;
import java.util.Locale;

final class Format
{
	private static final NumberFormat FULL = NumberFormat.getIntegerInstance(Locale.UK);

	private Format()
	{
	}

	/** Compact gp: 950, 12.5k, 1.25m, 2.1b. */
	static String gp(Long v)
	{
		if (v == null)
		{
			return "-";
		}
		long a = Math.abs(v);
		String s = v < 0 ? "-" : "";
		if (a >= 1_000_000_000L)
		{
			return s + trim(a / 1e9, 2) + "b";
		}
		if (a >= 1_000_000L)
		{
			return s + trim(a / 1e6, 2) + "m";
		}
		if (a >= 10_000L)
		{
			return s + trim(a / 1e3, 1) + "k";
		}
		return s + a;
	}

	/** Reads "5m", "500k", "1.2b", "2,500,000" or "2500000". Null if it isn't a positive amount. */
	static Long parseGp(String text)
	{
		if (text == null)
		{
			return null;
		}
		String t = text.trim().toLowerCase(Locale.UK).replace(",", "").replace(" ", "").replace("gp", "");
		if (t.isEmpty())
		{
			return null;
		}
		double mult = 1;
		char last = t.charAt(t.length() - 1);
		if (last == 'k' || last == 'm' || last == 'b')
		{
			mult = last == 'k' ? 1e3 : last == 'm' ? 1e6 : 1e9;
			t = t.substring(0, t.length() - 1);
		}
		try
		{
			double v = Double.parseDouble(t) * mult;
			return v >= 1 && v < 1e13 ? Math.round(v) : null;
		}
		catch (NumberFormatException e)
		{
			return null;
		}
	}

	static String full(Long v)
	{
		return v == null ? "-" : FULL.format(v);
	}

	static String pct(Integer basisPoints)
	{
		return basisPoints == null ? "-" : trim(basisPoints / 100.0, 2) + "%";
	}

	private static String trim(double v, int digits)
	{
		String s = String.format(Locale.UK, "%." + digits + "f", v);
		if (s.contains("."))
		{
			s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
		}
		return s;
	}
}
