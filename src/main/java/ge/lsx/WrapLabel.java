package ge.lsx;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import javax.swing.JLabel;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import net.runelite.client.ui.FontManager;

/**
 * Text that wraps to the sidebar. Swing scales widths given in HTML ("width:190px" lays out at about 247), and a
 * plain HTML label asks for the height of its text on a single line, so this measures the text itself.
 */
class WrapLabel extends JLabel
{
	private final int wrapWidth;

	WrapLabel(String text, Color color, int wrapWidth)
	{
		this.wrapWidth = wrapWidth;
		setFont(FontManager.getRunescapeSmallFont());
		setForeground(color);
		setAlignmentX(LEFT_ALIGNMENT);
		setPlainText(text);
	}

	void setPlainText(String text)
	{
		String safe = text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
		setText("<html>" + safe + "</html>");
	}

	@Override
	public Dimension getPreferredSize()
	{
		View v = (View) getClientProperty(BasicHTML.propertyKey);
		if (v == null)
		{
			return super.getPreferredSize();
		}
		Insets in = getInsets();
		int w = wrapWidth - in.left - in.right;
		v.setSize(w, 0);
		return new Dimension(wrapWidth, (int) Math.ceil(v.getPreferredSpan(View.Y_AXIS)) + in.top + in.bottom);
	}

	@Override
	public Dimension getMinimumSize()
	{
		return getPreferredSize();
	}

	@Override
	public Dimension getMaximumSize()
	{
		return getPreferredSize();
	}
}
