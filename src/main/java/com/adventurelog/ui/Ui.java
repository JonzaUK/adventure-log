package com.adventurelog.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.Border;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.util.LinkBrowser;

/** Colours, fonts and small builders shared by the sidebar and the window. */
final class Ui
{
	static final Color BG = new Color(0x1E1B16);
	static final Color CARD = new Color(0x2B2620);
	static final Color CARD_HI = new Color(0x3A3228);
	static final Color EDGE = new Color(0x4A3F30);
	static final Color GOLD = new Color(0xFF981F);
	static final Color PARCHMENT = new Color(0xE8C66A);
	static final Color TEXT = new Color(0xD8D2C4);
	static final Color DIM = new Color(0x958B7A);
	static final Color OK = new Color(0x6FCF6F);
	static final Color BAD = new Color(0xE07060);
	static final Color LINK = new Color(0x7FB8FF);
	static final String WIKI = "https://oldschool.runescape.wiki/w/";

	private Ui()
	{
	}

	static String wiki(String page)
	{
		try
		{
			return WIKI + URLEncoder.encode(page.replace(' ', '_'), StandardCharsets.UTF_8.name()).replace("%2F", "/");
		}
		catch (java.io.UnsupportedEncodingException e)
		{
			return WIKI;
		}
	}

	static String gp(long v)
	{
		if (v >= 10_000_000)
		{
			return (v / 1_000_000) + "M";
		}
		if (v >= 100_000)
		{
			return (v / 1000) + "k";
		}
		return NumberFormat.getIntegerInstance(Locale.ENGLISH).format(v) + " gp";
	}

	static Font title()
	{
		return FontManager.getRunescapeBoldFont().deriveFont(20f);
	}

	static Font heading()
	{
		return FontManager.getRunescapeBoldFont().deriveFont(16f);
	}

	static Font body()
	{
		return FontManager.getRunescapeFont().deriveFont(16f);
	}

	static Font small()
	{
		return FontManager.getRunescapeSmallFont();
	}

	static JLabel label(String text, Font font, Color color)
	{
		JLabel l = new JLabel(text);
		l.setFont(font);
		l.setForeground(color);
		return l;
	}

	/** A label that opens a web page when clicked. */
	static JLabel link(String text, String url, Font font)
	{
		JLabel l = label(text, font, LINK);
		l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		l.setToolTipText(url);
		l.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				LinkBrowser.browse(url);
			}
		});
		return l;
	}

	static void onClick(JComponent c, Runnable r)
	{
		c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		c.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				r.run();
			}
		});
	}

	static Border cardBorder(Color accent)
	{
		return BorderFactory.createCompoundBorder(
			BorderFactory.createMatteBorder(0, 3, 0, 0, accent),
			BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(EDGE), BorderFactory.createEmptyBorder(6, 8, 6, 8)));
	}

	/** A vertical card that fills the width of its column. */
	static JPanel card(Color accent)
	{
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		p.setBackground(CARD);
		p.setBorder(cardBorder(accent));
		p.setAlignmentX(Component.LEFT_ALIGNMENT);
		return p;
	}

	static JPanel column()
	{
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		p.setBackground(BG);
		p.setAlignmentX(Component.LEFT_ALIGNMENT);
		return p;
	}

	static JPanel row(int gap)
	{
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, gap, 2));
		p.setOpaque(false);
		p.setAlignmentX(Component.LEFT_ALIGNMENT);
		return p;
	}

	/** A small rounded tag, e.g. "multi" or "70 → 75". */
	static JLabel chip(String text, Color fg, Color bg)
	{
		JLabel l = label(text, small(), fg);
		l.setOpaque(true);
		l.setBackground(bg);
		l.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(EDGE), BorderFactory.createEmptyBorder(1, 5, 1, 5)));
		return l;
	}

	static Component gap(int h)
	{
		return Box.createRigidArea(new Dimension(0, h));
	}

	static JLabel section(String text)
	{
		JLabel l = label(text, heading(), PARCHMENT);
		l.setBorder(BorderFactory.createEmptyBorder(12, 0, 4, 0));
		l.setAlignmentX(Component.LEFT_ALIGNMENT);
		return l;
	}

	static String esc(String s)
	{
		return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	static Color background()
	{
		return ColorScheme.DARKER_GRAY_COLOR;
	}
}
