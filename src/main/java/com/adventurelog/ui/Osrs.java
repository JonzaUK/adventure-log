package com.adventurelog.ui;

import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.plaf.basic.BasicScrollBarUI;

/**
 * Controls drawn in the style of the game's interfaces: bevelled stone buttons and tabs, and the brown
 * scrollbars with arrow boxes. They paint themselves, so they look the same whatever RuneLite's theme is.
 */
final class Osrs
{
	static final Color STONE = new Color(0x4A3E30);
	static final Color STONE_LIGHT = new Color(0x5E4F3C);
	static final Color STONE_DARK = new Color(0x3A3026);
	static final Color BEVEL_HI = new Color(0x7A6650);
	static final Color BEVEL_LO = new Color(0x15110D);
	static final Color PRESSED = new Color(0x6E2A1C);
	static final Color PRESSED_DARK = new Color(0x4E1C12);
	static final Color TRACK = new Color(0x231E18);

	private Osrs()
	{
	}

	/** Text with the game's one-pixel black drop shadow. */
	static void shadowText(Graphics2D g, String s, int x, int y, Color c)
	{
		g.setColor(Color.BLACK);
		g.drawString(s, x + 1, y + 1);
		g.setColor(c);
		g.drawString(s, x, y);
	}

	/** A bevelled stone box: raised, or pressed in. */
	static void stone(Graphics2D g, int x, int y, int w, int h, boolean pressed, boolean hover)
	{
		Color top = pressed ? PRESSED : hover ? STONE_LIGHT.brighter() : STONE_LIGHT;
		Color bottom = pressed ? PRESSED_DARK : hover ? STONE : STONE_DARK;
		g.setPaint(new GradientPaint(0, y, top, 0, y + h, bottom));
		g.fillRect(x, y, w, h);
		g.setColor(BEVEL_LO);
		g.drawRect(x, y, w - 1, h - 1);
		g.setColor(pressed ? BEVEL_LO.brighter() : BEVEL_HI);
		g.drawLine(x + 1, y + 1, x + w - 3, y + 1);
		g.drawLine(x + 1, y + 1, x + 1, y + h - 3);
		g.setColor(pressed ? BEVEL_HI.darker() : new Color(0x2A221A));
		g.drawLine(x + 2, y + h - 2, x + w - 2, y + h - 2);
		g.drawLine(x + w - 2, y + 2, x + w - 2, y + h - 2);
	}

	/** A stone button; as a toggle, a selected one is pressed in and red, like the combat style buttons. */
	static class StoneButton extends JToggleButton
	{
		private final boolean toggle;
		private boolean hover;

		StoneButton(String text, Icon icon, boolean toggle)
		{
			super(text, icon);
			this.toggle = toggle;
			setFont(Ui.body());
			setForeground(Ui.GOLD);
			setContentAreaFilled(false);
			setBorderPainted(false);
			setFocusPainted(false);
			setOpaque(false);
			setRolloverEnabled(true);
			setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
			setIconTextGap(5);
			addMouseListener(new java.awt.event.MouseAdapter()
			{
				@Override
				public void mouseEntered(java.awt.event.MouseEvent e)
				{
					hover = true;
					repaint();
				}

				@Override
				public void mouseExited(java.awt.event.MouseEvent e)
				{
					hover = false;
					repaint();
				}
			});
			if (!toggle)
			{
				// a plain button springs back after the click
				addActionListener(e -> setSelected(false));
			}
		}

		@Override
		public Dimension getPreferredSize()
		{
			FontMetrics fm = getFontMetrics(getFont());
			Insets in = getInsets();
			int w = fm.stringWidth(getText()) + in.left + in.right;
			int h = fm.getHeight() + in.top + in.bottom;
			if (getIcon() != null)
			{
				w += getIcon().getIconWidth() + getIconTextGap();
				h = Math.max(h, getIcon().getIconHeight() + 6);
			}
			return new Dimension(w, h);
		}

		@Override
		protected void paintComponent(Graphics g0)
		{
			Graphics2D g = (Graphics2D) g0.create();
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
			boolean down = toggle ? isSelected() : getModel().isPressed();
			stone(g, 0, 0, getWidth(), getHeight(), down, hover && !down);
			FontMetrics fm = g.getFontMetrics(getFont());
			g.setFont(getFont());
			int tw = fm.stringWidth(getText());
			int iw = getIcon() != null ? getIcon().getIconWidth() + getIconTextGap() : 0;
			int x = (getWidth() - tw - iw) / 2 + (down ? 1 : 0);
			int dy = down ? 1 : 0;
			if (getIcon() != null)
			{
				getIcon().paintIcon(this, g, x, (getHeight() - getIcon().getIconHeight()) / 2 + dy);
			}
			int ty = (getHeight() - fm.getHeight()) / 2 + fm.getAscent() + dy;
			shadowText(g, getText(), x + iw, ty, !isEnabled() ? Ui.DIM : down && toggle ? Color.WHITE : getForeground());
			g.dispose();
		}
	}

	static StoneButton button(String text)
	{
		return new StoneButton(text, null, false);
	}

	static StoneButton toggle(String text, Icon icon, boolean selected)
	{
		StoneButton b = new StoneButton(text, icon, true);
		b.setSelected(selected);
		return b;
	}

	/** A row of stone tabs over a card stack, like the game's interface tabs. */
	static final class Tabs extends JPanel
	{
		private final JPanel strip = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
		private final JPanel cards = new JPanel(new CardLayout());
		private final ButtonGroup group = new ButtonGroup();
		private final List<StoneButton> buttons = new ArrayList<>();
		private int selected;
		IntConsumer onChange = i -> { };

		Tabs()
		{
			super(new java.awt.BorderLayout());
			setOpaque(false);
			strip.setOpaque(false);
			strip.setBorder(BorderFactory.createEmptyBorder(6, 8, 0, 8));
			cards.setOpaque(false);
			JPanel rule = new JPanel(new java.awt.BorderLayout())
			{
				@Override
				protected void paintComponent(Graphics g)
				{
					g.setColor(BEVEL_LO);
					g.fillRect(0, getHeight() - 2, getWidth(), 1);
					g.setColor(STONE);
					g.fillRect(0, getHeight() - 1, getWidth(), 1);
				}
			};
			rule.setOpaque(false);
			rule.add(strip);
			add(rule, java.awt.BorderLayout.NORTH);
			add(cards, java.awt.BorderLayout.CENTER);
		}

		void addTab(String title, Icon icon, Component c)
		{
			int i = buttons.size();
			StoneButton b = new StoneButton(title, icon, true)
			{
				@Override
				protected void paintComponent(Graphics g0)
				{
					Graphics2D g = (Graphics2D) g0.create();
					boolean on = isSelected();
					// a tab: raised stone with no bottom edge when selected, so it joins the page below
					g.setPaint(new GradientPaint(0, 0, on ? STONE_LIGHT : STONE_DARK, 0, getHeight(), on ? STONE : TRACK));
					g.fillRect(0, 0, getWidth(), getHeight());
					g.setColor(BEVEL_LO);
					g.drawLine(0, 0, getWidth() - 1, 0);
					g.drawLine(0, 0, 0, getHeight() - 1);
					g.drawLine(getWidth() - 1, 0, getWidth() - 1, getHeight() - 1);
					g.setColor(on ? BEVEL_HI : STONE);
					g.drawLine(1, 1, getWidth() - 2, 1);
					g.drawLine(1, 1, 1, getHeight() - 1);
					FontMetrics fm = g.getFontMetrics(getFont());
					g.setFont(getFont());
					int iw = getIcon() != null ? getIcon().getIconWidth() + getIconTextGap() : 0;
					int x = (getWidth() - fm.stringWidth(getText()) - iw) / 2;
					if (getIcon() != null)
					{
						getIcon().paintIcon(this, g, x, (getHeight() - getIcon().getIconHeight()) / 2);
					}
					shadowText(g, getText(), x + iw, (getHeight() - fm.getHeight()) / 2 + fm.getAscent(), on ? Ui.GOLD : Ui.DIM);
					g.dispose();
				}
			};
			b.setFont(Ui.heading());
			b.setBorder(BorderFactory.createEmptyBorder(6, 16, 6, 16));
			b.addActionListener(e -> select(i));
			group.add(b);
			buttons.add(b);
			strip.add(b);
			cards.add(c, String.valueOf(i));
			if (i == 0)
			{
				b.setSelected(true);
			}
		}

		void select(int i)
		{
			selected = i;
			buttons.get(i).setSelected(true);
			((CardLayout) cards.getLayout()).show(cards, String.valueOf(i));
			onChange.accept(i);
		}

		int selected()
		{
			return selected;
		}

		/** Narrower tabs, for the sidebar. */
		void compact()
		{
			buttons.forEach(b -> b.setBorder(BorderFactory.createEmptyBorder(6, 7, 6, 7)));
		}
	}

	/** Give a scroll pane the game's scrollbars. */
	static JScrollPane scroll(JScrollPane s)
	{
		s.setBorder(BorderFactory.createLineBorder(BEVEL_LO));
		s.getViewport().setBackground(Ui.CARD);
		style(s.getVerticalScrollBar());
		style(s.getHorizontalScrollBar());
		s.setCorner(JScrollPane.LOWER_RIGHT_CORNER, new JPanel()
		{
			{
				setBackground(TRACK);
			}
		});
		return s;
	}

	static void style(JScrollBar bar)
	{
		bar.setUI(new ScrollUI());
		bar.setOpaque(true);
		bar.setBackground(TRACK);
		bar.setPreferredSize(bar.getOrientation() == JScrollBar.VERTICAL ? new Dimension(16, 0) : new Dimension(0, 16));
		bar.setUnitIncrement(16);
	}

	private static final class ScrollUI extends BasicScrollBarUI
	{
		@Override
		protected void paintTrack(Graphics g0, JComponent c, Rectangle r)
		{
			Graphics2D g = (Graphics2D) g0;
			g.setColor(TRACK);
			g.fillRect(r.x, r.y, r.width, r.height);
			g.setColor(BEVEL_LO);
			g.drawRect(r.x, r.y, r.width - 1, r.height - 1);
		}

		@Override
		protected void paintThumb(Graphics g0, JComponent c, Rectangle r)
		{
			if (r.isEmpty() || !scrollbar.isEnabled())
			{
				return;
			}
			Graphics2D g = (Graphics2D) g0.create();
			stone(g, r.x, r.y, r.width, r.height, false, isThumbRollover());
			// grip lines in the middle of the thumb
			g.setColor(BEVEL_LO);
			boolean v = scrollbar.getOrientation() == JScrollBar.VERTICAL;
			int cx = r.x + r.width / 2;
			int cy = r.y + r.height / 2;
			for (int i = -3; i <= 3; i += 3)
			{
				if (v)
				{
					g.drawLine(r.x + 4, cy + i, r.x + r.width - 5, cy + i);
				}
				else
				{
					g.drawLine(cx + i, r.y + 4, cx + i, r.y + r.height - 5);
				}
			}
			g.dispose();
		}

		@Override
		protected JButton createDecreaseButton(int orientation)
		{
			return new Arrow(orientation);
		}

		@Override
		protected JButton createIncreaseButton(int orientation)
		{
			return new Arrow(orientation);
		}
	}

	/** The stone box with a gold arrow at each end of a scrollbar. */
	private static final class Arrow extends JButton
	{
		private final int dir;

		Arrow(int dir)
		{
			this.dir = dir;
			setBorder(null);
			setFocusable(false);
			setContentAreaFilled(false);
			setOpaque(false);
		}

		@Override
		public Dimension getPreferredSize()
		{
			return new Dimension(16, 16);
		}

		@Override
		protected void paintComponent(Graphics g0)
		{
			Graphics2D g = (Graphics2D) g0.create();
			int w = getWidth();
			int h = getHeight();
			stone(g, 0, 0, w, h, getModel().isPressed(), getModel().isRollover());
			int cx = w / 2;
			int cy = h / 2;
			Polygon p = new Polygon();
			switch (dir)
			{
				case NORTH:
					p.addPoint(cx - 4, cy + 2);
					p.addPoint(cx + 4, cy + 2);
					p.addPoint(cx, cy - 3);
					break;
				case SOUTH:
					p.addPoint(cx - 4, cy - 2);
					p.addPoint(cx + 4, cy - 2);
					p.addPoint(cx, cy + 3);
					break;
				case WEST:
					p.addPoint(cx + 2, cy - 4);
					p.addPoint(cx + 2, cy + 4);
					p.addPoint(cx - 3, cy);
					break;
				default:
					p.addPoint(cx - 2, cy - 4);
					p.addPoint(cx - 2, cy + 4);
					p.addPoint(cx + 3, cy);
			}
			g.translate(1, 1);
			g.setColor(Color.BLACK);
			g.fillPolygon(p);
			g.translate(-1, -1);
			g.setColor(Ui.GOLD);
			g.fillPolygon(p);
			g.dispose();
		}
	}

	/** A dark inset text box like the game's search boxes. */
	static JTextField field(JTextField f)
	{
		f.setOpaque(true);
		f.setBackground(TRACK);
		f.setForeground(Ui.PARCHMENT);
		f.setCaretColor(Ui.GOLD);
		f.setSelectionColor(PRESSED);
		f.setSelectedTextColor(Color.WHITE);
		f.setFont(Ui.body());
		f.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 1, 0, 0, BEVEL_LO), BorderFactory.createMatteBorder(0, 0, 1, 1, BEVEL_HI)),
			BorderFactory.createEmptyBorder(4, 6, 4, 6)));
		return f;
	}
}
