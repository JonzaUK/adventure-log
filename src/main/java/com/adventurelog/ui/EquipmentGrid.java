package com.adventurelog.ui;

import com.adventurelog.slayer.SlayerAdvisor;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.ToLongFunction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import net.runelite.client.util.LinkBrowser;

/**
 * A gear set laid out like the game's Worn Equipment tab: one box per slot with the item's icon, a
 * tooltip with its price and what it still needs, and a click that opens its Wiki page. Used by both
 * the sidebar and the window.
 */
final class EquipmentGrid
{
	/** The Worn Equipment tab's layout. */
	/** Slot names short enough for a small empty slot. */
	private static final java.util.Map<String, String> SHORT = new java.util.HashMap<>();
	static
	{
		String[][] pairs = {{"head", "Head"}, {"cape", "Cape"}, {"neck", "Neck"}, {"ammo", "Ammo"}, {"weapon", "Wpn"},
			{"body", "Body"}, {"shield", "Shld"}, {"legs", "Legs"}, {"hands", "Hand"}, {"feet", "Feet"}, {"ring", "Ring"}};
		for (String[] p : pairs)
		{
			SHORT.put(p[0], p[1]);
		}
	}

	static final String[][] GRID = {
		{null, "head", null},
		{"cape", "neck", "ammo"},
		{"weapon", "body", "shield"},
		{null, "legs", null},
		{"hands", "feet", "ring"}};

	/** Yours, Budget, Best. */
	static final String[] TIERS = {"Yours", "Budget", "Best"};

	interface Icons
	{
		/** The item's icon, or null; repaint runs once a still-loading icon arrives. */
		Icon icon(String item, Runnable repaint);
	}

	private EquipmentGrid()
	{
	}

	static String itemFor(SlayerAdvisor.Slot s, int tier)
	{
		return s == null ? null : tier == 0 ? s.yours : tier == 1 ? s.budget : s.bis;
	}

	/** The grid for one of the three sets; cell is the box size in pixels (44 in the window). */
	static JPanel grid(SlayerAdvisor.Advice ad, int tier, Icons icons, ToLongFunction<String> price, int cell)
	{
		Map<String, SlayerAdvisor.Slot> bySlot = new HashMap<>();
		ad.slots.forEach(s -> bySlot.put(s.slot, s));
		JPanel grid = new JPanel(new GridBagLayout());
		grid.setBackground(new Color(0x3E3529));
		grid.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Ui.EDGE, 2), BorderFactory.createEmptyBorder(6, 6, 6, 6)));
		GridBagConstraints c = new GridBagConstraints();
		c.insets = new Insets(3, 3, 3, 3);
		for (int y = 0; y < GRID.length; y++)
		{
			for (int x = 0; x < 3; x++)
			{
				c.gridx = x;
				c.gridy = y;
				String slot = GRID[y][x];
				if (slot == null)
				{
					JPanel blank = new JPanel();
					blank.setOpaque(false);
					blank.setPreferredSize(new Dimension(cell, cell));
					grid.add(blank, c);
					continue;
				}
				grid.add(slotBox(slot, bySlot.get(slot), tier, icons, price, cell), c);
			}
		}
		return grid;
	}

	private static JPanel slotBox(String slot, SlayerAdvisor.Slot s, int tier, Icons icons, ToLongFunction<String> price, int cell)
	{
		JPanel box = new JPanel(new BorderLayout());
		box.setPreferredSize(new Dimension(cell, cell));
		box.setBackground(new Color(0x2A241C));
		String item = itemFor(s, tier);
		boolean locked = s != null && tier == 2 && !s.bisNeeds.isEmpty();
		box.setBorder(BorderFactory.createLineBorder(locked ? Ui.BAD : item != null ? Ui.EDGE : new Color(0x342D24)));
		JLabel l = new JLabel();
		l.setHorizontalAlignment(SwingConstants.CENTER);
		l.setIcon(item == null ? null : icons.icon(item, l::repaint));
		if (item == null)
		{
			// an empty slot shows its name, as the game's tab does with its slot pictures
			l.setText(SHORT.getOrDefault(slot, slot));
			l.setFont(Ui.small());
			l.setForeground(new Color(0x5E5444));
		}
		else if (l.getIcon() == null)
		{
			l.setText(item.substring(0, Math.min(5, item.length())));
			l.setFont(Ui.small());
			l.setForeground(Ui.TEXT);
		}
		box.add(l, BorderLayout.CENTER);
		box.setToolTipText(tooltip(slot, s, item, tier, price));
		if (item != null)
		{
			Ui.onClick(box, () -> LinkBrowser.browse(Ui.wiki(item)));
		}
		return box;
	}

	static String tooltip(String slot, SlayerAdvisor.Slot s, String item, int tier, ToLongFunction<String> price)
	{
		if (s == null)
		{
			return slot + ": nothing recommended";
		}
		StringBuilder b = new StringBuilder("<html><b>").append(Ui.esc(item != null ? item : "Nothing")).append("</b> <i>").append(slot).append("</i>");
		if (item != null && item.equals(s.yours))
		{
			b.append("<br><font color='#6FCF6F'>You own it</font>");
		}
		long p = item != null ? price.applyAsLong(item) : -1;
		if (p > 0)
		{
			b.append("<br>").append(Ui.gp(p));
		}
		if (tier == 2 && !s.bisNeeds.isEmpty())
		{
			b.append("<br><font color='#E07060'>Needs ").append(Ui.esc(String.join(", ", s.bisNeeds))).append("</font>");
		}
		if (tier != 2 && s.bis != null && !s.bis.equals(item))
		{
			b.append("<br>Best in slot: ").append(Ui.esc(s.bis));
		}
		if (item != null)
		{
			b.append("<br><i>Click for its Wiki page</i>");
		}
		return b.append("</html>").toString();
	}
}
