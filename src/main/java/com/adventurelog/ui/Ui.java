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

	/** A left-aligned row that wraps onto more lines when it runs out of width. */
	static JPanel row(int gap)
	{
		JPanel p = new JPanel(new WrapLayout(gap, 2));
		p.setOpaque(false);
		p.setAlignmentX(Component.LEFT_ALIGNMENT);
		return p;
	}

	/** Plain text that wraps to the width it's given. */
	static javax.swing.JTextArea text(String text, Font font, Color color)
	{
		javax.swing.JTextArea t = new javax.swing.JTextArea(text)
		{
			@Override
			public void setBounds(int x, int y, int w, int h)
			{
				boolean resized = w != getWidth();
				super.setBounds(x, y, w, h);
				if (resized)
				{
					// its height depends on its width, which it only learns here: lay the page out again
					revalidate();
				}
			}

			@Override
			public Dimension getMaximumSize()
			{
				return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
			}
		};
		t.setFont(font);
		t.setForeground(color);
		t.setOpaque(false);
		t.setEditable(false);
		t.setFocusable(false);
		t.setLineWrap(true);
		t.setWrapStyleWord(true);
		t.setBorder(BorderFactory.createEmptyBorder(1, 2, 1, 2));
		t.setAlignmentX(Component.LEFT_ALIGNMENT);
		return t;
	}

	/**
	 * FlowLayout that reports the height it really needs when its components wrap onto several lines
	 * (FlowLayout itself always asks for one line, so the rest gets cut off).
	 */
	static final class WrapLayout extends FlowLayout
	{
		WrapLayout(int hgap, int vgap)
		{
			super(FlowLayout.LEFT, hgap, vgap);
		}

		@Override
		public Dimension preferredLayoutSize(java.awt.Container target)
		{
			return size(target, true);
		}

		@Override
		public Dimension minimumLayoutSize(java.awt.Container target)
		{
			Dimension d = size(target, false);
			d.width -= getHgap() + 1;
			return d;
		}

		private Dimension size(java.awt.Container target, boolean preferred)
		{
			synchronized (target.getTreeLock())
			{
				int width = target.getSize().width;
				java.awt.Container c = target;
				while (width == 0 && c.getParent() != null)
				{
					c = c.getParent();
					width = c.getSize().width;
				}
				if (width == 0)
				{
					width = Integer.MAX_VALUE;
				}
				java.awt.Insets in = target.getInsets();
				int max = width - (in.left + in.right + getHgap() * 2);
				Dimension out = new Dimension(0, 0);
				int rowW = 0;
				int rowH = 0;
				for (Component m : target.getComponents())
				{
					if (!m.isVisible())
					{
						continue;
					}
					Dimension d = preferred ? m.getPreferredSize() : m.getMinimumSize();
					if (rowW + d.width > max && rowW > 0)
					{
						out.width = Math.max(out.width, rowW);
						out.height += rowH + getVgap();
						rowW = 0;
						rowH = 0;
					}
					rowW += d.width + (rowW > 0 ? getHgap() : 0);
					rowH = Math.max(rowH, d.height);
				}
				out.width = Math.max(out.width, rowW);
				out.height += rowH;
				out.width += in.left + in.right + getHgap() * 2;
				out.height += in.top + in.bottom + getVgap() * 2;
				return out;
			}
		}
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

	/** "40 min", "3.5 h", "120 h". */
	static String hours(double h)
	{
		if (h < 1)
		{
			return Math.max(1, Math.round(h * 60)) + " min";
		}
		return h < 10 ? String.format(java.util.Locale.ENGLISH, "%.1f h", h) : Math.round(h) + " h";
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
