package com.adventurelog.ui;

import com.adventurelog.AdventureLogConfig;
import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.History;
import com.adventurelog.plan.Planner;
import com.adventurelog.plan.Route;
import com.adventurelog.slayer.SlayerAdvisor;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.image.BufferedImage;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToLongFunction;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.runelite.client.util.LinkBrowser;

/**
 * The content of the large Adventure Log window: the same planner and Slayer advice as the sidebar, laid out with
 * room to breathe, item and skill icons, and an equipment-screen view of each gear set.
 * Only touched on the Swing thread.
 */
public class AdventureLogView extends JPanel
{
	private static final String AUTO = "Current task";
	private static final String BLOCKS = "Block & skip advice";
	private static final String POINTS = "Slayer points";
	private final GameData data;
	private final Planner planner;
	private final SlayerAdvisor advisor;
	private final AdventureLogConfig config;
	private final ToLongFunction<String> price;
	private final PanelActions actions;

	private final JLabel accountLine = Ui.label("", Ui.small(), Ui.DIM);
	private final JTextField search = new JTextField();
	private final DefaultListModel<Goal> goalModel = new DefaultListModel<>();
	private final JList<Goal> goals = new JList<>(goalModel);
	private final List<Goal> allGoals = new ArrayList<>();
	/** The Route planner's page; while the My goals tab draws, routeBody points at its page instead. */
	private final JPanel planBody = Ui.column();
	private final JPanel myBody = Ui.column();
	private final JPanel myList = Ui.column();
	private JPanel routeBody = planBody;
	public static final int TAB_ROUTE = 0, TAB_MINE = 1, TAB_SLAYER = 2, TAB_BOSSES = 3;
	private final DefaultListModel<String> taskModel = new DefaultListModel<>();
	private final JList<String> tasks = new JList<>(taskModel);
	private final JPanel slayerBody = Ui.column();
	private final DefaultListModel<String> bossModel = new DefaultListModel<>();
	private final JList<String> bossList = new JList<>(bossModel);
	private final JPanel bossBody = Ui.column();
	private String bossStyle;
	private final Osrs.Tabs tabs = new Osrs.Tabs();
	private final Map<String, ImageIcon> iconCache = new HashMap<>();
	/** Whether each goal is already within reach, worked out once per account update. */
	private final Map<Goal, Boolean> readyCache = new HashMap<>();
	/** Closest goals for the current account, worked out when the Closest filter is first shown. */
	private Map<Goal, Planner.Distance> closest;
	/** The Suggested list, worked out when first shown and again when the account changes. */
	private Map<Goal, Planner.Suggestion> suggested;
	private List<Goal> suggestedOrder;
	private List<Goal> closestOrder;
	private String category = "all";
	/** Told which goal is picked, so the plugin can remember it. */
	/** Called with {kind, key, name} when a goal is picked. */
	public java.util.function.Consumer<String[]> onGoal = g -> { };

	private Account account = new Account();
	private String currentTask;
	private String taskArea;
	private String style;
	private int tier = 2;
	/** Redraw on every update even while hidden (for tests). */
	public boolean forceRedraw;

	public AdventureLogView(GameData data, Planner planner, SlayerAdvisor advisor, AdventureLogConfig config,
		ToLongFunction<String> price, PanelActions actions)
	{
		super(new BorderLayout());
		this.data = data;
		this.planner = planner;
		this.advisor = advisor;
		this.config = config;
		this.price = price;
		this.actions = actions;
		setBackground(Ui.BG);

		JPanel header = new JPanel(new BorderLayout());
		header.setBackground(Ui.CARD);
		header.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 2, 0, Ui.GOLD),
			BorderFactory.createEmptyBorder(8, 12, 8, 12)));
		header.add(Ui.label("Adventure Log", Ui.title(), Ui.GOLD), BorderLayout.WEST);
		header.add(accountLine, BorderLayout.EAST);
		add(header, BorderLayout.NORTH);

		tabs.addTab("Route planner", icon(actions.itemImage("Quest point cape", tabs::repaint)), split(goalSide(), planBody));
		tabs.addTab("My goals", icon(actions.itemImage("Achievement diary cape", tabs::repaint)), split(mySide(), myBody));
		tabs.addTab("Slayer", icon(actions.skillIcon("Slayer")), split(taskSide(), slayerBody));
		tabs.addTab("Bosses", icon(actions.itemImage("Vorkath's head", tabs::repaint)), split(bossSide(), bossBody));
		add(tabs, BorderLayout.CENTER);
		// the on-screen box follows the route you're looking at
		tabs.onChange = i -> {
			if (i == TAB_MINE)
			{
				showMyGoals();
			}
			else if (i == TAB_ROUTE)
			{
				showRoute();
			}
		};
		showRoute();
		showMyGoals();
		showSlayer();
	}

	// ---- layout helpers -------------------------------------------------------------------------

	private static ImageIcon icon(BufferedImage img)
	{
		return img == null ? null : new ImageIcon(img);
	}

	private JPanel split(Component left, JPanel body)
	{
		JPanel wrap = new TrackWidth();
		wrap.setBackground(Ui.BG);
		wrap.setBorder(BorderFactory.createEmptyBorder(10, 14, 14, 14));
		wrap.add(body, BorderLayout.NORTH);
		JScrollPane scroll = Osrs.scroll(new JScrollPane(wrap, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER));
		scroll.setBorder(null);
		scroll.getViewport().setBackground(Ui.BG);
		JPanel sp = new JPanel(new BorderLayout());
		sp.setBackground(Ui.BG);
		left.setPreferredSize(new Dimension(260, 0));
		sp.add(left, BorderLayout.WEST);
		sp.add(scroll, BorderLayout.CENTER);
		return sp;
	}

	/** While a search refills a list, its selection changes aren't a pick. */
	private boolean listFiltering;

	/**
	 * A search box over a list of names: typing narrows the list (the special entries at the top,
	 * like "Current task", stay). The shown page doesn't change until a name is picked.
	 */
	private JTextField searchBox(JList<String> list, DefaultListModel<String> model, List<String> all, String tip)
	{
		JTextField f = new JTextField();
		Osrs.field(f);
		f.setToolTipText(tip);
		f.getDocument().addDocumentListener(new DocumentListener()
		{
			private void run()
			{
				String q = f.getText().trim().toLowerCase(Locale.ROOT);
				String sel = list.getSelectedValue();
				listFiltering = true;
				try
				{
					model.clear();
					for (String v : all)
					{
						boolean special = AUTO.equals(v) || BLOCKS.equals(v) || POINTS.equals(v);
						if (q.isEmpty() || !special && v.toLowerCase(Locale.ROOT).contains(q))
						{
							model.addElement(v);
						}
					}
					if (sel != null && model.contains(sel))
					{
						list.setSelectedValue(sel, true);
					}
				}
				finally
				{
					listFiltering = false;
				}
			}

			@Override
			public void insertUpdate(DocumentEvent e)
			{
				run();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				run();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				run();
			}
		});
		return f;
	}

	private JPanel sideList(JComponent top, JList<?> list)
	{
		JPanel p = new JPanel(new BorderLayout(0, 6));
		p.setBackground(Ui.CARD);
		p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		if (top != null)
		{
			p.add(top, BorderLayout.NORTH);
		}
		list.setBackground(Ui.CARD);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		JScrollPane s = Osrs.scroll(new JScrollPane(list));
		p.add(s, BorderLayout.CENTER);
		return p;
	}

	private ImageIcon itemIcon(String item, Runnable repaint)
	{
		if (item == null)
		{
			return null;
		}
		ImageIcon cached = iconCache.get(item);
		if (cached != null)
		{
			return cached;
		}
		BufferedImage img = actions.itemImage(item, repaint);
		if (img == null)
		{
			return null;
		}
		ImageIcon icon = new ImageIcon(img);
		iconCache.put(item, icon);
		return icon;
	}

	/** An item icon label that repaints itself once the icon has loaded. */
	private JLabel itemLabel(String item)
	{
		JLabel l = new JLabel();
		l.setPreferredSize(new Dimension(36, 32));
		l.setHorizontalAlignment(SwingConstants.CENTER);
		l.setIcon(itemIcon(item, l::repaint));
		return l;
	}

	/** A panel that fits the scroll pane's width, so cards wrap to the window instead of running off it. */
	private static final class TrackWidth extends JPanel implements javax.swing.Scrollable
	{
		TrackWidth()
		{
			super(new BorderLayout());
		}

		public Dimension getPreferredScrollableViewportSize()
		{
			return getPreferredSize();
		}

		public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d)
		{
			return 16;
		}

		public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d)
		{
			return r.height - 32;
		}

		public boolean getScrollableTracksViewportWidth()
		{
			return true;
		}

		public boolean getScrollableTracksViewportHeight()
		{
			return false;
		}
	}

	// ---- route planner --------------------------------------------------------------------------

	private static final class Goal
	{
		final String kind;
		final String key;
		final String name;

		Goal(String kind, String key, String name)
		{
			this.kind = kind;
			this.key = key;
			this.name = name;
		}

		@Override
		public String toString()
		{
			return name;
		}
	}

	private JPanel goalSide()
	{
		data.quests.forEach((k, q) -> {
			if (!q.hidden)
			{
				allGoals.add(new Goal("diary".equals(q.kind) ? "diary" : "quest", k, q.name));
			}
		});
		data.bosses.keySet().forEach(b -> allGoals.add(new Goal("boss", b, b)));
		Planner.CAPES.forEach((k, n) -> allGoals.add(new Goal("cape", k, n)));
		planner.caTiers().forEach(t -> allGoals.add(new Goal("ca", t, "Combat Achievements: " + t)));
		// 99 in each skill; any other level is found by typing it, e.g. "70 agility"
		Planner.SKILLS.forEach(s -> allGoals.add(new Goal("skill", Planner.skillKey(s, 99), "99 " + s)));
		data.items.forEach((k, it) -> {
			if (!it.materialOnly && (!it.recipes.isEmpty() || !it.drops.isEmpty()))
			{
				allGoals.add(new Goal("item", k, k));
			}
		});
		// items a quest unlocks for wearing are goals too (e.g. the dragon scimitar)
		java.util.Set<String> listed = new java.util.HashSet<>();
		allGoals.forEach(g -> listed.add(g.name));
		// and items a quest gives or lets you buy (e.g. Barrows gloves)
		planner.rewardItemNames().forEach(n -> {
			if (listed.add(n))
			{
				allGoals.add(new Goal("item", n, n));
			}
		});
		data.wearQuests.keySet().forEach(n -> {
			if (listed.add(n))
			{
				allGoals.add(new Goal("item", n, n));
			}
		});
		// and gear bought with a minigame's points (Void, Graceful, ...)
		data.shopRewards.keySet().forEach(n -> {
			if (listed.add(n))
			{
				allGoals.add(new Goal("item", n, n));
			}
		});
		allGoals.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
		search.setToolTipText("Search quests, diaries, bosses and items, or type a skill goal like \"70 agility\"");
		Osrs.field(search);
		search.getDocument().addDocumentListener(new DocumentListener()
		{
			public void insertUpdate(DocumentEvent e)
			{
				filter();
			}

			public void removeUpdate(DocumentEvent e)
			{
				filter();
			}

			public void changedUpdate(DocumentEvent e)
			{
				filter();
			}
		});
		goals.setCellRenderer(new DefaultListCellRenderer()
		{
			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus)
			{
				JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, sel, focus);
				Goal g = (Goal) value;
				if ("log".equals(g.kind))
				{
					History.Summary wk = History.since(actions.history(), System.currentTimeMillis() - WEEK);
					l.setText("<html><b>" + Ui.esc(g.name) + "</b> <font color='#958B7A'>this week: " + Ui.esc(wk.text()) + "</font></html>");
					l.setFont(Ui.body());
					l.setIcon(null);
					l.setBorder(BorderFactory.createEmptyBorder(5, 4, 5, 4));
					l.setBackground(sel ? Ui.CARD_HI : Ui.CARD);
					l.setForeground(Ui.GOLD);
					return l;
				}
				if ("multi".equals(g.kind))
				{
					int n = actions.myGoals().size();
					l.setText("<html><b>★ " + Ui.esc(g.name) + "</b> <font color='#958B7A'>" + (n == 0 ? "empty: add goals to plan them together" : n + " goal" + (n == 1 ? "" : "s") + " planned together") + "</font></html>");
					l.setFont(Ui.body());
					l.setIcon(null);
					l.setBorder(BorderFactory.createEmptyBorder(5, 4, 5, 4));
					l.setBackground(sel ? Ui.CARD_HI : Ui.CARD);
					l.setForeground(Ui.GOLD);
					return l;
				}
				Planner.Suggestion sug = "suggested".equals(category) && suggested != null ? suggested.get(g) : null;
				Planner.Distance dist = "closest".equals(category) && closest != null ? closest.get(g) : null;
				if (sug != null)
				{
					l.setText("<html>" + Ui.esc(g.name) + " <font color='" + (sug.distance.ready ? "#6FCF6F" : "#FFB83F") + "'>· "
						+ Ui.esc(sug.distance.text()) + "</font><br><font color='#958B7A'>" + Ui.esc(sug.why) + "</font></html>");
				}
				else if (dist != null)
				{
					l.setText("<html>" + Ui.esc(g.name) + " <font color='#958B7A'>" + g.kind + "</font> <font color='" + (dist.ready ? "#6FCF6F" : "#FFB83F")
						+ "'>· " + Ui.esc(dist.text()) + "</font></html>");
				}
				else
				{
					boolean ok = !account.levels.isEmpty() && ready(g);
					l.setText("<html>" + Ui.esc(g.name) + " <font color='#958B7A'>" + g.kind + "</font>"
						+ (account.levels.isEmpty() || "ca".equals(g.kind) || "cape".equals(g.kind) || "skill".equals(g.kind) ? "" : ok ? " <font color='#6FCF6F'>· Ready</font>" : " <font color='#C0604F'>· Locked</font>") + "</html>");
				}
				l.setFont(Ui.body());
				BufferedImage sk = "skill".equals(g.kind) ? actions.skillIcon(g.key.split(":")[0]) : null;
				l.setIcon("item".equals(g.kind) ? itemIcon(g.key, goals::repaint) : sk != null ? new ImageIcon(sk.getScaledInstance(16, 16, java.awt.Image.SCALE_SMOOTH)) : null);
				l.setIconTextGap(6);
				l.setBorder(BorderFactory.createEmptyBorder(3, 4, 3, 4));
				l.setBackground(sel ? Ui.CARD_HI : Ui.CARD);
				l.setForeground(sel ? Ui.GOLD : Ui.TEXT);
				return l;
			}
		});
		goals.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting())
			{
				showRoute();
			}
		});
		filter();
		JPanel top = new JPanel(new BorderLayout(0, 6));
		top.setOpaque(false);
		top.add(search, BorderLayout.NORTH);
		JPanel cats = new JPanel(new GridLayout(3, 0, 2, 2));
		cats.setOpaque(false);
		ButtonGroup cg = new ButtonGroup();
		String[][] kinds = {{"all", "All"}, {"suggested", "Suggested"}, {"closest", "Closest"}, {"quest", "Quests"}, {"boss", "Bosses"}, {"item", "Items"}, {"diary", "Diaries"}, {"skill", "Skills"}, {"big", "Capes/CAs"}};
		for (String[] k : kinds)
		{
			JToggleButton b = Osrs.toggle(k[1], null, k[0].equals(category));
			b.setFont(Ui.small());
			b.setBorder(BorderFactory.createEmptyBorder(4, 2, 4, 2));
			b.addActionListener(e -> {
				category = k[0];
				filter();
			});
			cg.add(b);
			cats.add(b);
		}
		top.add(cats, BorderLayout.CENTER);
		return sideList(top, goals);
	}

	private Route plan(Goal g)
	{
		if ("multi".equals(g.kind))
		{
			List<String[]> pairs = new ArrayList<>();
			actions.myGoals().forEach(m -> pairs.add(new String[]{m[0], m[1]}));
			return planner.planGoals(pairs, account, price);
		}
		return planner.planGoal(g.kind, g.key, account, price);
	}

	private static boolean met(Route r)
	{
		return r.todo().isEmpty() && r.skills.stream().allMatch(Route.SkillNeed::met) && (r.qp == null || r.qp.met())
			&& (r.combat == null || r.combat.met()) && r.others.stream().allMatch(o -> o.met || !o.blocking)
			&& r.steps.isEmpty() && r.kills.isEmpty();
	}

	private boolean ready(Goal g)
	{
		if ("multi".equals(g.kind) || "log".equals(g.kind) || "cape".equals(g.kind) || "ca".equals(g.kind))
		{
			return false;
		}
		return readyCache.computeIfAbsent(g, k -> {
			try
			{
				return met(plan(k));
			}
			catch (RuntimeException e)
			{
				return false;
			}
		});
	}

	private void filter()
	{
		String q = search.getText().trim().toLowerCase(Locale.ROOT);
		goalModel.clear();
		if ("all".equals(category) && (q.isEmpty() || PROGRESS_LOG.toLowerCase(Locale.ROOT).contains(q)))
		{
			goalModel.addElement(new Goal("log", "", PROGRESS_LOG));
		}
		// "70 agility" or "agility 70": a skill level goal
		String typed = Planner.parseSkillGoal(q);
		if (typed != null && ("all".equals(category) || "skill".equals(category)))
		{
			goalModel.addElement(new Goal("skill", typed, Planner.skillGoalName(typed)));
		}
		if ("suggested".equals(category))
		{
			if (suggested == null)
			{
				List<String[]> list = new ArrayList<>();
				allGoals.forEach(g -> list.add(new String[]{g.kind, g.key, g.name}));
				suggested = new HashMap<>();
				suggestedOrder = new ArrayList<>();
				for (Planner.Suggestion sg : planner.suggestions(list, account, price, 40))
				{
					Goal g = allGoals.stream().filter(x -> x.kind.equals(sg.distance.kind) && x.key.equals(sg.distance.key)).findFirst().orElse(null);
					if (g != null)
					{
						suggested.put(g, sg);
						suggestedOrder.add(g);
					}
				}
			}
			for (Goal g : suggestedOrder)
			{
				if (q.isEmpty() || g.name.toLowerCase(Locale.ROOT).contains(q))
				{
					goalModel.addElement(g);
				}
			}
			return;
		}
		if ("closest".equals(category))
		{
			if (closest == null)
			{
				List<String[]> list = new ArrayList<>();
				allGoals.forEach(g -> list.add(new String[]{g.kind, g.key, g.name}));
				closest = new HashMap<>();
				closestOrder = new ArrayList<>();
				for (Planner.Distance d : planner.closest(list, account, price, 100))
				{
					Goal g = allGoals.stream().filter(x -> x.kind.equals(d.kind) && x.key.equals(d.key)).findFirst().orElse(null);
					if (g != null)
					{
						closest.put(g, d);
						closestOrder.add(g);
					}
				}
			}
			for (Goal g : closestOrder)
			{
				if (q.isEmpty() || g.name.toLowerCase(Locale.ROOT).contains(q))
				{
					goalModel.addElement(g);
				}
			}
			return;
		}
		for (Goal g : allGoals)
		{
			if (goalModel.size() >= 300)
			{
				break;
			}
			if (typed != null && "skill".equals(g.kind) && g.key.equals(typed))
			{
				continue;
			}
			if (("all".equals(category) || category.equals(g.kind) || "big".equals(category) && ("cape".equals(g.kind) || "ca".equals(g.kind))) && (q.isEmpty() || g.name.toLowerCase(Locale.ROOT).contains(q)))
			{
				goalModel.addElement(g);
			}
		}
	}

	private static void selectToggle(java.awt.Container c, String label)
	{
		for (java.awt.Component k : c.getComponents())
		{
			if (k instanceof JToggleButton && label.equals(((JToggleButton) k).getText()))
			{
				((JToggleButton) k).setSelected(true);
			}
			else if (k instanceof java.awt.Container)
			{
				selectToggle((java.awt.Container) k, label);
			}
		}
	}

	/** Pick a goal from outside (e.g. the sidebar). */
	/** Open the Slayer tab on what to spend Slayer points on. */
	public void selectPoints()
	{
		tabs.select(TAB_SLAYER);
		tasks.setSelectedValue(POINTS, true);
	}

	/** Open the Slayer tab on its block and skip advice. */
	public void selectBlocks()
	{
		tabs.select(TAB_SLAYER);
		tasks.setSelectedValue(BLOCKS, true);
	}

	/** Open the Bosses tab on this boss. */
	public void selectBoss(String name)
	{
		tabs.select(TAB_BOSSES);
		bossList.setSelectedValue(name, true);
	}

	/** Show one of the goal list's categories ("suggested", "closest", ...) with the search cleared, and open its first goal. */
	public void selectCategory(String kind, String label)
	{
		tabs.select(0);
		search.setText("");
		category = kind;
		selectToggle(this, label);
		filter();
		if (!goalModel.isEmpty())
		{
			goals.setSelectedIndex(0);
		}
	}

	public void selectGoal(String name)
	{
		if (Planner.MY_GOALS.equals(name))
		{
			tabs.select(TAB_MINE);
			return;
		}
		search.setText(name);
		if (!goalModel.isEmpty())
		{
			goals.setSelectedIndex(0);
		}
		tabs.select(0);
	}

	private void showRoute()
	{
		routeBody = planBody;
		showRoute(goals.getSelectedValue(), tabs.selected() == TAB_ROUTE);
	}

	/** The My goals tab: every goal on the list planned as one route. */
	private void showMyGoals()
	{
		fillMyList();
		routeBody = myBody;
		try
		{
			showRoute(new Goal("multi", "", Planner.MY_GOALS), tabs.selected() == TAB_MINE);
		}
		finally
		{
			routeBody = planBody;
		}
	}

	/** The My goals tab's left side: the goals on the list, each with a way to open or remove it. */
	private JPanel mySide()
	{
		JPanel p = new JPanel(new BorderLayout(0, 6));
		p.setBackground(Ui.CARD);
		p.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		JPanel wrap = new JPanel(new BorderLayout());
		wrap.setBackground(Ui.CARD);
		wrap.add(myList, BorderLayout.NORTH);
		JScrollPane sc = Osrs.scroll(new JScrollPane(wrap, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER));
		sc.setBorder(null);
		p.add(sc, BorderLayout.CENTER);
		return p;
	}

	private void fillMyList()
	{
		myList.removeAll();
		List<String[]> mine = actions.myGoals();
		myList.add(Ui.label(mine.isEmpty() ? "No goals yet" : mine.size() + " goal" + (mine.size() == 1 ? "" : "s"), Ui.heading(), Ui.GOLD));
		myList.add(Ui.gap(6));
		for (String[] m : mine)
		{
			JPanel row = new JPanel(new BorderLayout(4, 0));
			row.setBackground(Ui.CARD_HI);
			row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Ui.EDGE),
				BorderFactory.createEmptyBorder(2, 4, 2, 4)));
			row.setAlignmentX(LEFT_ALIGNMENT);
			row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
			JLabel name = Ui.label(m[2], Ui.body(), Ui.TEXT);
			if ("item".equals(m[0]))
			{
				name.setIcon(itemIcon(m[1], myList::repaint));
			}
			name.setToolTipText("Open " + m[2] + " on its own in the Route planner");
			Ui.onClick(name, () -> selectGoal(m[2]));
			row.add(name, BorderLayout.CENTER);
			JLabel x = Ui.label("✕", Ui.body(), Ui.BAD);
			x.setToolTipText("Take " + m[2] + " off your goals");
			Ui.onClick(x, () -> {
				List<String[]> list = new ArrayList<>(actions.myGoals());
				list.removeIf(o -> o[0].equals(m[0]) && o[1].equals(m[1]));
				actions.setMyGoals(list);
				goalsChanged();
			});
			row.add(x, BorderLayout.EAST);
			myList.add(row);
			myList.add(Ui.gap(4));
		}
		myList.add(Ui.gap(6));
		javax.swing.JTextArea help = Ui.text("Add goals from the Route planner with \"+ Add to my goals\". They're planned as one route: "
			+ "quests and levels they share count once. Click a goal to open it on its own.", Ui.small(), Ui.DIM);
		help.setBackground(Ui.CARD);
		myList.add(help);
		refresh(myList);
	}

	private void showRoute(Goal g, boolean follow)
	{
		routeBody.removeAll();
		if (g == null)
		{
			routeBody.add(Ui.label("Pick a goal on the left to see the route to it.", Ui.body(), Ui.DIM));
			refresh(routeBody);
			return;
		}
		if ("log".equals(g.kind))
		{
			showLog();
			return;
		}
		if ("multi".equals(g.kind) && actions.myGoals().isEmpty())
		{
			routeBody.add(Ui.label(Planner.MY_GOALS, Ui.title(), Ui.GOLD));
			routeBody.add(Ui.gap(6));
			routeBody.add(Ui.text("Your goal list is empty. In the Route planner, open any goal and click \"+ Add to my goals\". Goals on the list are planned as one route, with shared quests and levels counted once.", Ui.body(), Ui.TEXT));
			refresh(routeBody);
			return;
		}
		if (follow)
		{
			onGoal.accept(new String[]{g.kind, g.key, g.name});
		}
		Route r = plan(g);

		JPanel head = Ui.row(8);
		if ("item".equals(g.kind))
		{
			head.add(itemLabel(g.key));
		}
		head.add(Ui.label(r.goal, Ui.title(), Ui.GOLD));
		if ("multi".equals(g.kind))
		{
			routeBody.add(head);
			routeBody.add(Ui.text("Planned together: quests and levels they share count once, and each goal's last step is marked.",
				Ui.small(), Ui.DIM));
			routeBody.add(Ui.gap(6));
		}
		else
		{
			head.add(Ui.link("Wiki", Ui.wiki(r.skillGoal != null ? r.skillGoal : r.goal), Ui.small()));
			boolean in = actions.myGoals().stream().anyMatch(m -> m[0].equals(g.kind) && m[1].equals(g.key));
			Osrs.StoneButton add = Osrs.button(in ? "In my goals ✓" : "+ Add to my goals");
			add.setFont(Ui.small());
			add.setToolTipText(in ? "Click to take it off your goal list" : "Plan it together with your other goals: shared quests and levels count once");
			add.addActionListener(e -> {
				List<String[]> list = new ArrayList<>(actions.myGoals());
				if (in)
				{
					list.removeIf(m -> m[0].equals(g.kind) && m[1].equals(g.key));
				}
				else
				{
					list.add(new String[]{g.kind, g.key, g.name});
				}
				actions.setMyGoals(list);
				goalsChanged();
			});
			if (!"ca".equals(g.kind))
			{
				head.add(add);
			}
			routeBody.add(head);
		}
		if (account.unclaimed.contains(g.key))
		{
			JPanel claim = Ui.card(Ui.GOLD);
			claim.add(Ui.text("You've done every task in this diary. Claim the reward from the diary's NPC to get its "
				+ "benefits (the reward item and perks).", Ui.body(), Ui.GOLD));
			routeBody.add(claim);
			routeBody.add(Ui.gap(6));
		}

		if (r.ca != null)
		{
			caView(r.ca);
			refresh(routeBody);
			return;
		}
		List<Route.QuestStep> todo = r.todo();
		boolean met = met(r);
		Route.QpPlan qpPlan = planner.planQuestPoints(r, account, price);
		Route.XpPlan xpPlan = planner.planXpQuests(r, account, price, qpPlan);
		Route.Journey jy = planner.planJourney(r, account, qpPlan, xpPlan);
		routeBody.add(summary(r, jy));
		long membersQuests = todo.stream().filter(q -> data.quests.get(q.key).members).count();
		if (Boolean.FALSE.equals(account.members) && membersQuests > 0)
		{
			JPanel warn = Ui.card(Ui.BAD);
			warn.add(Ui.text("This goal needs a members account: " + membersQuests + " of the quests on the route are members-only.", Ui.body(), Ui.BAD));
			routeBody.add(warn);
			routeBody.add(Ui.gap(6));
		}
		long buy = "item".equals(g.kind) && !account.ironman ? price.applyAsLong(g.key) : -1;
		if (buy > 0)
		{
			JPanel quick = Ui.card(Ui.PARCHMENT);
			List<String> wear = advisor.wearNeeds(g.key, account);
			quick.add(Ui.label("<html><b>Quickest route:</b> buy it for about " + Ui.gp(buy) + " on the Grand Exchange."
				+ (account.owns(g.key) ? " You already have one." : "") + "</html>", Ui.body(), Ui.TEXT));
			if (!wear.isEmpty())
			{
				quick.add(Ui.label("To wear it you'll need " + String.join(", ", wear) + ".", Ui.body(), Ui.BAD));
			}
			quick.add(Ui.label(wear.isEmpty() ? "The steps below are for getting it yourself."
				: "The steps below cover what wearing it needs, and getting it yourself.", Ui.small(), Ui.DIM));
			routeBody.add(quick);
			routeBody.add(Ui.gap(6));
		}
		List<Object[]> parts = "item".equals(g.kind) && !account.owns(g.key) ? planner.buyParts(g.key, account, price) : null;
		if (parts != null)
		{
			// can't be bought itself, but every part can: buying them and making it is the quick way
			JPanel quick = Ui.card(Ui.PARCHMENT);
			long total = 0;
			List<String> names = new ArrayList<>();
			for (Object[] p : parts)
			{
				int qty = (int) p[1];
				long each = (long) p[2];
				boolean have = account.owns((String) p[0]);
				total += have ? 0 : each * qty;
				names.add((qty > 1 ? qty + " × " : "") + p[0] + (have ? " (you have it)" : " (~" + Ui.gp(each * qty) + ")"));
			}
			List<String> skills = planner.recipeSkills(g.key);
			quick.add(Ui.text("Quickest route: buy " + String.join(" and ", names) + " on the Grand Exchange, about "
				+ Ui.gp(total) + " in all, and make it yourself" + (skills.isEmpty() ? "." : " (needs " + String.join(", ", skills) + ")."), Ui.body(), Ui.TEXT));
			List<String> wear = advisor.wearNeeds(g.key, account);
			if (!wear.isEmpty())
			{
				quick.add(Ui.label("To wear it you'll need " + String.join(", ", wear) + ".", Ui.body(), Ui.BAD));
			}
			quick.add(Ui.label("The steps below are for getting the parts yourself.", Ui.small(), Ui.DIM));
			routeBody.add(quick);
			routeBody.add(Ui.gap(6));
		}
		JPanel next = Ui.card(met ? Ui.OK : Ui.GOLD);
		next.setBackground(Ui.CARD_HI);
		Route.Step first = jy.first();
		if (met)
		{
			next.add(Ui.label("You meet every requirement.", Ui.heading(), Ui.OK));
		}
		else if (first != null)
		{
			next.add(Ui.label("Next step", Ui.small(), Ui.DIM));
			next.add(stepLine(first, true));
		}
		else
		{
			next.add(Ui.label("Nothing on this route can be started yet; see what's missing below.", Ui.heading(), Ui.PARCHMENT));
		}
		routeBody.add(next);
		if ("diary".equals(g.kind) && !planner.impliedDone(account).contains(g.key))
		{
			diaryTasks(g.key);
		}

		List<Route.SkillNeed> skills = new ArrayList<>();
		r.skills.forEach(s -> {
			if (s.have < s.level)
			{
				skills.add(s);
			}
		});
		if (!skills.isEmpty() || r.qp != null && !r.qp.met() || r.combat != null && !r.combat.met())
		{
			routeBody.add(Ui.section("Levels to reach"));
			JPanel grid = new JPanel(new GridLayout(0, 4, 6, 6));
			grid.setOpaque(false);
			grid.setAlignmentX(Component.LEFT_ALIGNMENT);
			for (Route.SkillNeed s : skills)
			{
				int t = jy.trained.getOrDefault(s.skill, 0);
				int q = s.level - s.have - t;
				String note = t == 0 ? "quests cover it" : q > 0 ? "train " + t + ", quests " + q : "train " + t;
				JPanel tile = levelTile(actions.skillIcon(s.skill), s.skill, s.have, s.level, String.join(", ", s.why), note);
				tile.setToolTipText("<html>For " + Ui.esc(String.join(", ", s.why)) + "<br>" + (t == 0
					? "The XP from quests in the steps below gets you there: no training needed."
					: "Train " + t + " level" + (t == 1 ? "" : "s") + " yourself" + (q > 0 ? "; the quests' XP gives the other " + q : "")
					+ ". The steps say when.") + "</html>");
				grid.add(tile);
			}
			if (r.qp != null && !r.qp.met())
			{
				grid.add(levelTile(null, "Quest points", r.qp.have, r.qp.need, r.qp.why, null));
			}
			if (r.combat != null && !r.combat.met())
			{
				grid.add(levelTile(null, "Combat", r.combat.have, r.combat.need, r.combat.why, null));
			}
			routeBody.add(grid);
		}
		if (!r.xpChoices.isEmpty())
		{
			java.util.Set<String> from = new java.util.LinkedHashSet<>();
			r.xpChoices.forEach(c -> from.add(c.substring(0, c.indexOf(": "))));
			javax.swing.JTextArea t = Ui.text("Not counted, since you pick the skill: lamps or XP choices from " + String.join(", ", from)
				+ ". Hover for details.", Ui.small(), Ui.DIM);
			StringBuilder tip = new StringBuilder("<html><div style='width:420px'>");
			r.xpChoices.forEach(c -> tip.append("• ").append(Ui.esc(c)).append("<br>"));
			t.setToolTipText(tip.append("</div></html>").toString());
			routeBody.add(Ui.gap(4));
			routeBody.add(t);
		}
		if (qpPlan != null && !qpPlan.enough())
		{
			routeBody.add(Ui.gap(4));
			routeBody.add(Ui.text("Quests you can do give only " + (qpPlan.base + qpPlan.gain) + " of the " + qpPlan.need + " quest points needed"
				+ (Boolean.FALSE.equals(account.members) ? "; the rest need a members account." : "."), Ui.body(), Ui.BAD));
		}

		if (!jy.steps.isEmpty())
		{
			JPanel stepHead = Ui.row(10);
			stepHead.add(Ui.section("Step by step (" + jy.steps.size() + ")"));
			Osrs.StoneButton copy = Osrs.button("Copy steps");
			copy.setFont(Ui.small());
			copy.setToolTipText("Copy the steps as text, to paste into a chat");
			copy.addActionListener(e -> {
				java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(jy.toText(r.goal)), null);
				copy.setText("Copied ✓");
			});
			stepHead.add(copy);
			routeBody.add(stepHead);
			routeBody.add(Ui.text("Quests first, as soon as you can do them, so their XP comes before any training. "
				+ "Train only where a step says so, and only to the level that step needs.", Ui.small(), Ui.DIM));
			List<String> doneOnRoute = new ArrayList<>();
			r.quests.stream().filter(q -> q.done)
				.forEach(q -> doneOnRoute.add(q.name + (account.unclaimed.contains(q.key) ? " (reward not claimed)" : "")));
			if (!doneOnRoute.isEmpty())
			{
				routeBody.add(Ui.text("✓ Already done: " + String.join(", ", doneOnRoute), Ui.small(), Ui.OK));
			}
			routeBody.add(Ui.gap(4));
			int i = 1;
			for (Route.Step st : jy.steps)
			{
				boolean training = st.quest == null;
				JPanel row = Ui.card(training ? Ui.GOLD : i == 1 ? Ui.OK : Ui.EDGE);
				if (training)
				{
					row.setBackground(Ui.CARD_HI);
				}
				JPanel line = Ui.row(6);
				line.add(Ui.label(i++ + ".", Ui.body(), Ui.DIM));
				line.add(stepLine(st, false));
				row.add(line);
				routeBody.add(row);
				routeBody.add(Ui.gap(3));
			}
		}
		if (!jy.stuck.isEmpty())
		{
			routeBody.add(Ui.text("Can't be fitted in yet: " + String.join(", ", jy.stuck), Ui.body(), Ui.BAD));
		}

		if (!r.steps.isEmpty())
		{
			// the steps above say how to get each; this is the shopping list, with what you have
			routeBody.add(Ui.section("Items on the way"));
			for (Route.ItemStep s : r.steps)
			{
				JPanel row = Ui.card(account.owns(s.item) ? Ui.OK : Ui.EDGE);
				JPanel line = Ui.row(8);
				line.add(itemLabel(s.item));
				line.add(Ui.chip(s.how.substring(0, 1).toUpperCase(Locale.ROOT) + s.how.substring(1), Ui.PARCHMENT, Ui.CARD_HI));
				line.add(Ui.label((s.qty > 1 ? s.qty + " × " : "") + s.item, Ui.body(), Ui.TEXT));
				if (s.from != null)
				{
					line.add(Ui.label(("claim".equals(s.how) || "reward".equals(s.how) ? "after " : "from ") + s.from, Ui.body(), Ui.DIM));
				}
				if ("earn".equals(s.how))
				{
					line.add(Ui.chip(s.note, Ui.GOLD, Ui.CARD_HI));
				}
				else if (s.note != null)
				{
					row.setToolTipText(s.note);
				}
				long p = price.applyAsLong(s.item);
				if ("buy".equals(s.how) && p > 0)
				{
					line.add(Ui.label("~" + Ui.gp(p * s.qty), Ui.small(), Ui.DIM));
				}
				if (account.owns(s.item))
				{
					line.add(Ui.chip("have", Ui.OK, Ui.CARD_HI));
				}
				row.add(line);
				routeBody.add(row);
				routeBody.add(Ui.gap(3));
			}
		}

		List<String> also = new ArrayList<>();
		r.others.stream().filter(o -> !o.met).forEach(o -> also.add(o.text + (o.blocking ? "" : " (optional)")));
		if (!also.isEmpty())
		{
			routeBody.add(Ui.section("Also needed"));
			also.forEach(a -> routeBody.add(Ui.text("•  " + a, Ui.body(), Ui.TEXT)));
		}
		if (!r.choices.isEmpty())
		{
			routeBody.add(Ui.gap(6));
			r.choices.forEach(c -> routeBody.add(Ui.label("Chose the closest of: " + c, Ui.small(), Ui.DIM)));
		}
		refresh(routeBody);
	}

	/** The goal list: each goal with a button to take it off. */
	private JPanel myGoalsCard()
	{
		JPanel card = Ui.card(Ui.EDGE);
		card.add(Ui.text("Planned together: quests and levels they share count once, and each goal's last step is marked.",
			Ui.small(), Ui.DIM));
		JPanel row = Ui.row(6);
		for (String[] m : actions.myGoals())
		{
			JPanel chip = Ui.row(2);
			chip.setOpaque(true);
			chip.setBackground(Ui.CARD_HI);
			chip.setBorder(BorderFactory.createLineBorder(Ui.EDGE));
			if ("item".equals(m[0]))
			{
				chip.add(itemLabel(m[1]));
			}
			chip.add(Ui.label(" " + m[2] + " ", Ui.body(), Ui.TEXT));
			JLabel x = Ui.label("✕ ", Ui.body(), Ui.BAD);
			x.setToolTipText("Take " + m[2] + " off your goals");
			Ui.onClick(x, () -> {
				List<String[]> list = new ArrayList<>(actions.myGoals());
				list.removeIf(o -> o[0].equals(m[0]) && o[1].equals(m[1]));
				actions.setMyGoals(list);
				goalsChanged();
			});
			chip.add(x);
			row.add(chip);
		}
		card.add(row);
		return card;
	}

	/** The goal list changed: refresh the list and the page. */
	public void goalsChanged()
	{
		Goal sel = goals.getSelectedValue();
		filter();
		if (sel != null)
		{
			for (int i = 0; i < goalModel.size(); i++)
			{
				Goal g = goalModel.get(i);
				if (g.kind.equals(sel.kind) && g.key.equals(sel.key))
				{
					goals.setSelectedIndex(i);
					return;
				}
			}
		}
		showRoute();
		showMyGoals();
	}

	/** One step: a quest with the levels its XP gives, or what to train and what for. */
	private JPanel stepLine(Route.Step st, boolean big)
	{
		JPanel line = Ui.row(6);
		java.awt.Font f = big ? Ui.heading() : Ui.body();
		if (st.quest != null)
		{
			if ("start".equals(st.kind))
			{
				line.add(Ui.label("Start", f, Ui.TEXT));
			}
			line.add(Ui.link(st.quest.name, Ui.wiki(st.quest.name), f));
			if ("qp".equals(st.reason))
			{
				line.add(Ui.chip("+" + st.qpGain + " QP", Ui.GOLD, Ui.CARD_HI));
			}
			else if ("xp".equals(st.reason))
			{
				line.add(Ui.chip("saves training", Ui.OK, Ui.CARD_HI));
			}
			if (st.quest.unlocks != null)
			{
				line.add(Ui.chip("unlocks " + st.quest.unlocks, Ui.PARCHMENT, Ui.CARD_HI));
			}
			if (st.completes != null && !st.completes.equals(Planner.MY_GOALS) && actions.myGoals().size() > 1)
			{
				line.add(Ui.chip("★ goal done", Ui.GOLD, Ui.CARD));
			}
			st.levels.forEach((sk, v) -> {
				JLabel l = Ui.chip(sk + " " + v[0] + " → " + v[1], Ui.OK, Ui.CARD_HI);
				BufferedImage ic = actions.skillIcon(sk);
				if (ic != null)
				{
					l.setIcon(new ImageIcon(ic.getScaledInstance(14, 14, java.awt.Image.SCALE_SMOOTH)));
				}
				line.add(l);
			});
			st.lamps.forEach((sk, x) -> {
				JLabel l = Ui.chip("lamp: +" + NumberFormat.getIntegerInstance(Locale.ENGLISH).format(Math.round(x)) + " " + sk, Ui.GOLD, Ui.CARD_HI);
				l.setToolTipText("<html>A lamp or reward where you pick the skill. The plan puts it into " + Ui.esc(sk)
					+ ";<br>change where lamps go in the plugin's settings.</html>");
				line.add(l);
			});
			if (st.lampsKept > 0)
			{
				line.add(Ui.chip("keep " + st.lampsKept + " lamp" + (st.lampsKept == 1 ? "" : "s") + " for later", Ui.DIM, Ui.CARD_HI));
			}
			for (Route.Boost b : st.boosts)
			{
				JLabel l = Ui.chip("boost " + b.skill + " " + b.from + " → " + b.to + ": " + b.item, Ui.GOLD, Ui.CARD_HI);
				BufferedImage ic = actions.itemImage(b.item, line::repaint);
				if (ic != null)
				{
					l.setIcon(new ImageIcon(ic.getScaledInstance(16, 14, java.awt.Image.SCALE_SMOOTH)));
				}
				long gp = price.applyAsLong(b.item);
				l.setToolTipText("<html>This requirement can be boosted. Drink or eat a " + Ui.esc(b.item)
					+ (gp > 0 ? " (about " + Ui.gp(gp) + ")" : "") + " just before you start the quest,<br>instead of training the last "
					+ (b.to - b.from) + " level" + (b.to - b.from == 1 ? "" : "s") + ". Turn this off with \"Use boosts\" in the plugin's settings.</html>");
				line.add(l);
			}
			return line;
		}
		if ("kill".equals(st.kind) || "item".equals(st.kind))
		{
			if ("item".equals(st.kind))
			{
				line.add(itemLabel(st.item.item));
			}
			line.add(Ui.label(st.text(), f, Ui.PARCHMENT));
			if ("item".equals(st.kind) && "buy".equals(st.item.how))
			{
				long p = price.applyAsLong(st.item.item);
				if (p > 0)
				{
					line.add(Ui.chip("~" + Ui.gp(p * st.item.qty), Ui.PARCHMENT, Ui.CARD_HI));
				}
			}
			if (st.completes != null && actions.myGoals().size() > 1)
			{
				line.add(Ui.chip("★ goal done", Ui.GOLD, Ui.CARD));
			}
			if (st.forWhat != null && st.item != null && !st.forWhat.equals(st.item.item) && !"kill".equals(st.kind))
			{
				line.add(Ui.label("for " + st.forWhat, Ui.small(), Ui.DIM));
			}
			return line;
		}
		if ("combat".equals(st.kind) && st.levels.isEmpty())
		{
			line.add(Ui.label("Raise your combat level " + st.have + " → " + st.need, f, Ui.GOLD));
		}
		else
		{
			line.add(Ui.label("Train", f, Ui.GOLD));
			st.levels.forEach((sk, v) -> {
				JLabel l = Ui.chip(sk + " " + v[0] + " → " + v[1], Ui.GOLD, Ui.CARD);
				BufferedImage ic = actions.skillIcon(sk);
				if (ic != null)
				{
					l.setIcon(new ImageIcon(ic.getScaledInstance(14, 14, java.awt.Image.SCALE_SMOOTH)));
				}
				line.add(l);
			});
		}
		line.add(Ui.label(("combat".equals(st.kind) ? "for combat level " + st.have + " → " + st.need + ", " : "") + "for " + st.forWhat
			+ (st.boostable ? " (a boost is fine)" : ""), Ui.small(), Ui.DIM));
		if (st.hours != null && st.hours > 0)
		{
			JLabel h = Ui.label("about " + Ui.hours(st.hours), Ui.small(), Ui.PARCHMENT);
			StringBuilder tip = new StringBuilder("<html>At efficient rates (Wise Old Man EHP), the fastest known methods:");
			st.levels.forEach((sk, v) -> {
				String m = planner.trainingMethod(sk, Planner.xpForLevel(v[0]), account.ironman);
				if (m != null)
				{
					tip.append("<br>").append(Ui.esc(sk)).append(": ").append(Ui.esc(m));
				}
			});
			h.setToolTipText(tip.append("<br>Most players train slower than this.</html>").toString());
			line.add(h);
		}
		return line;
	}

	/** The prototype's summary: quests left, levels to train, bosses to kill and how far along the route you are. */
	private JPanel summary(Route r, Route.Journey jy)
	{
		List<Route.QuestStep> todo = r.todo();
		int byHand = jy.trained.values().stream().mapToInt(Integer::intValue).sum();
		int pct = r.percent(account);
		actions.recordProgress(r.goal, pct);
		Integer weekAgo = actions.progressBefore(r.goal, 7);
		JPanel out = Ui.column();
		JPanel tiles = new JPanel(new GridLayout(1, 0, 8, 0));
		tiles.setOpaque(false);
		tiles.setAlignmentX(Component.LEFT_ALIGNMENT);
		if (r.cape != null)
		{
			tiles.add(stat(r.capeDone + " / " + r.capeTotal, r.cape.startsWith("Quest") ? "quests done" : "diaries done"));
		}
		tiles.add(stat(String.valueOf(jy.quests()), jy.quests() == 1 ? "quest to do" : "quests to do"));
		tiles.add(stat(String.valueOf(byHand), byHand == 1 ? "level to train by hand" : "levels to train by hand"));
		if (jy.trainHours > 0)
		{
			JPanel t = stat("≈ " + Ui.hours(jy.trainHours), "of training, at efficient rates");
			t.setToolTipText("<html>Training time at Wise Old Man's efficient rates (EHP): the fastest known methods, so most players take longer."
				+ (jy.noRate.isEmpty() ? "" : "<br>Not counted (no rate): " + Ui.esc(String.join(", ", jy.noRate))) + "</html>");
			tiles.add(t);
		}
		if (!r.kills.isEmpty())
		{
			tiles.add(stat(String.valueOf(r.kills.size()), r.kills.size() == 1 ? "boss to kill" : "bosses to kill"));
		}
		int gained = weekAgo == null ? 0 : pct - weekAgo;
		JPanel pt = stat(pct + "%", gained > 0 ? "of the way there, +" + gained + "% this week" : "of the way there");
		if (weekAgo != null)
		{
			pt.setToolTipText(weekAgo + "% a week ago (or when you first opened this goal, if later)");
		}
		tiles.add(pt);
		out.add(tiles);
		out.add(Ui.gap(6));
		out.add(progressBar(pct, pct + (r.cape != null ? "% of the " + (r.cape.startsWith("Quest") ? "quests" : "diaries") + " for the cape are done"
			: "% of the quests, levels and items on this route are done")));
		out.add(Ui.gap(8));
		return out;
	}

	private static JPanel progressBar(int pct, String tip)
	{
		JPanel bar = new JPanel()
		{
			@Override
			protected void paintComponent(java.awt.Graphics g)
			{
				int w = getWidth();
				int h = getHeight();
				g.setColor(Osrs.TRACK);
				g.fillRect(0, 0, w, h);
				// the game's progress bars: green over red
				g.setColor(new Color(0x8A1E12));
				g.fillRect(1, 1, w - 2, h - 2);
				g.setColor(new Color(0x2E8B2E));
				g.fillRect(1, 1, (w - 2) * pct / 100, h - 2);
				g.setColor(Color.BLACK);
				g.drawRect(0, 0, w - 1, h - 1);
			}
		};
		bar.setPreferredSize(new Dimension(10, 10));
		bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 10));
		bar.setAlignmentX(Component.LEFT_ALIGNMENT);
		bar.setToolTipText(tip);
		return bar;
	}

	/** Each task of a diary: what your account still lacks for it. How to do a task is Quest Helper's job. */
	private void diaryTasks(String key)
	{
		List<Planner.DiaryTaskState> ts = planner.diaryTasks(key, account);
		if (ts.isEmpty())
		{
			return;
		}
		long open = ts.stream().filter(t -> t.missing.isEmpty()).count();
		routeBody.add(Ui.section("The tasks (" + open + " of " + ts.size() + " need nothing more)"));
		routeBody.add(Ui.text("What each task needs that you don't have yet: levels, quests and combat. Items and how to do each task are "
			+ "left to Quest Helper. The plugin can't see which tasks you've already done.", Ui.small(), Ui.DIM));
		JPanel card = Ui.card(Ui.EDGE);
		for (Planner.DiaryTaskState t : ts)
		{
			JPanel line = new JPanel(new BorderLayout(8, 0));
			line.setOpaque(false);
			line.setAlignmentX(Component.LEFT_ALIGNMENT);
			line.add(Ui.label(t.missing.isEmpty() ? "✓" : "✗", Ui.body(), t.missing.isEmpty() ? Ui.OK : Ui.BAD), BorderLayout.WEST);
			JPanel txt = Ui.column();
			txt.add(Ui.text(t.task, Ui.body(), Ui.TEXT));
			if (!t.missing.isEmpty())
			{
				txt.add(Ui.text("needs " + String.join(", ", t.missing), Ui.small(), Ui.BAD));
			}
			line.add(txt, BorderLayout.CENTER);
			card.add(line);
		}
		routeBody.add(card);
	}

	/** A Combat Achievements tier: points so far, and the tasks to do next, grouped by monster. */
	private void caView(Route.CaPlan p)
	{
		JPanel tiles = new JPanel(new GridLayout(1, 0, 8, 0));
		tiles.setOpaque(false);
		tiles.setAlignmentX(Component.LEFT_ALIGNMENT);
		tiles.add(stat(p.have + " / " + p.need, "points"));
		tiles.add(stat(String.valueOf(p.left), "points to go"));
		long ready = p.picks.stream().filter(k -> k.ready || k.access == null).count();
		tiles.add(stat(String.valueOf(ready), "suggested tasks you can try now"));
		routeBody.add(tiles);
		routeBody.add(Ui.gap(6));
		int pct = p.need == 0 ? 100 : Math.min(100, Math.round(p.have * 100f / p.need));
		routeBody.add(progressBar(pct, p.have + " of the " + p.need + " points for " + p.tier));
		routeBody.add(Ui.gap(8));
		if (p.left == 0)
		{
			JPanel done = Ui.card(Ui.OK);
			done.add(Ui.label("You have the points for " + p.tier + ". Claim the reward from Ghommal in the Warriors' Guild.", Ui.heading(), Ui.OK));
			routeBody.add(done);
			return;
		}
		if (account.caPoints == null)
		{
			routeBody.add(Ui.text("Your Combat Achievement progress is read from the game once you log in; until then every task counts as not done.",
				Ui.small(), Ui.DIM));
			routeBody.add(Ui.gap(4));
		}
		routeBody.add(Ui.section("Tasks to do (" + p.picks.size() + ", " + p.picked + " points)"));
		routeBody.add(Ui.text("Tasks at monsters you can fight now come first, then easier tiers; tasks at the same monster are together, so one trip "
			+ "can cover several. How to do each task is on the Wiki.", Ui.small(), Ui.DIM));
		String monster = null;
		JPanel card = null;
		for (Route.CaPick k : p.picks)
		{
			if (!k.monster.equals(monster))
			{
				monster = k.monster;
				card = Ui.card(k.ready || k.access == null ? Ui.EDGE : Ui.BAD);
				JPanel h = Ui.row(8);
				h.add(Ui.label("None".equals(k.monster) ? "Any monster" : k.monster, Ui.heading(), Ui.GOLD));
				if (k.access != null)
				{
					h.add(Ui.label(k.ready ? "ready now" : "locked: " + k.access, Ui.small(), k.ready ? Ui.OK : Ui.BAD));
				}
				card.add(h);
				routeBody.add(Ui.gap(4));
				routeBody.add(card);
			}
			JPanel line = Ui.row(6);
			line.add(Ui.label(k.tier + " · " + k.points + " pt", Ui.small(), Ui.DIM));
			line.add(Ui.link(k.name, Ui.wiki(k.name), Ui.body()));
			line.add(Ui.label(k.type, Ui.small(), Ui.DIM));
			card.add(line);
			card.add(Ui.text(k.task, Ui.small(), Ui.TEXT));
		}
	}

	private static final String PROGRESS_LOG = "Progress log";
	private static final long DAY = 24L * 60 * 60 * 1000;
	private static final long WEEK = 7 * DAY;

	/** What the player has finished: counts for the week and month, then the log by day, newest first. */
	private void showLog()
	{
		List<History.Entry> log = actions.history();
		long now = System.currentTimeMillis();
		routeBody.add(Ui.label(PROGRESS_LOG, Ui.title(), Ui.GOLD));
		routeBody.add(Ui.gap(4));
		routeBody.add(Ui.text("Quests, diaries and levels you finish, noticed by the plugin while you play (and anything done "
			+ "elsewhere, the next time you log in with it). Kept in your RuneLite settings for this account only.", Ui.small(), Ui.DIM));
		routeBody.add(Ui.gap(8));
		JPanel tiles = new JPanel(new GridLayout(1, 0, 8, 0));
		tiles.setOpaque(false);
		tiles.setAlignmentX(Component.LEFT_ALIGNMENT);
		History.Summary wk = History.since(log, now - WEEK);
		History.Summary month = History.since(log, now - 30 * DAY);
		tiles.add(stat(String.valueOf(wk.quests), "quests this week"));
		tiles.add(stat(String.valueOf(wk.levels), "levels this week"));
		tiles.add(stat(String.valueOf(wk.diaries), "diaries this week"));
		tiles.add(stat(String.valueOf(month.quests + month.diaries), "quests done, 30 days"));
		tiles.add(stat(String.valueOf(month.levels), "levels, 30 days"));
		routeBody.add(tiles);
		routeBody.add(Ui.gap(10));

		// how the goals on the list moved this week
		JPanel goalsMoved = Ui.column();
		for (String[] m : actions.myGoals())
		{
			Integer was = null;
			Integer today;
			try
			{
				Route gr = planner.planGoal(m[0], m[1], account, price);
				was = actions.progressBefore(gr.goal, 7);
				today = gr.percent(account);
				actions.recordProgress(gr.goal, today);
			}
			catch (RuntimeException ex)
			{
				today = null;
			}
			if (was != null && today != null && !was.equals(today))
			{
				goalsMoved.add(Ui.label(m[2] + ": " + was + "% → " + today + "%", Ui.body(), Ui.TEXT));
			}
		}
		if (goalsMoved.getComponentCount() > 0)
		{
			routeBody.add(Ui.section("Your goals this week"));
			routeBody.add(goalsMoved);
			routeBody.add(Ui.gap(10));
		}

		if (log.isEmpty())
		{
			routeBody.add(Ui.text("Nothing logged yet. Finish a quest or gain a level and it shows up here.", Ui.body(), Ui.DIM));
			refresh(routeBody);
			return;
		}
		java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH);
		java.time.LocalDate today = History.date(now);
		java.time.LocalDate day = null;
		JPanel card = null;
		int shown = 0;
		for (int i = log.size() - 1; i >= 0 && shown < 150; i--, shown++)
		{
			History.Entry e = log.get(i);
			java.time.LocalDate d = History.date(e.t);
			if (!d.equals(day))
			{
				day = d;
				String name = d.equals(today) ? "Today" : d.equals(today.minusDays(1)) ? "Yesterday" : d.format(fmt);
				routeBody.add(Ui.section(name));
				card = Ui.card(Ui.GOLD);
				routeBody.add(card);
				routeBody.add(Ui.gap(6));
			}
			JLabel l;
			if ("level".equals(e.kind))
			{
				l = Ui.label("Level up: " + e.text, Ui.body(), Ui.TEXT);
				BufferedImage ic = actions.skillIcon(e.key);
				if (ic != null)
				{
					l.setIcon(icon(ic));
				}
			}
			else
			{
				String what = "diary".equals(e.kind) ? "Diary done: " : "miniquest".equals(e.kind) ? "Miniquest done: " : "Quest done: ";
				l = Ui.label(what + e.text, Ui.body(), Ui.GOLD);
			}
			card.add(l);
		}
		routeBody.add(Ui.gap(8));
		JLabel clear = Ui.label("Clear the log", Ui.small(), Ui.LINK);
		clear.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
		clear.addMouseListener(new java.awt.event.MouseAdapter()
		{
			@Override
			public void mouseClicked(java.awt.event.MouseEvent ev)
			{
				if (javax.swing.JOptionPane.showConfirmDialog(routeBody, "Delete the whole progress log for this account?", PROGRESS_LOG,
					javax.swing.JOptionPane.YES_NO_OPTION) == javax.swing.JOptionPane.YES_OPTION)
				{
					actions.clearHistory();
					showRoute();
				}
			}
		});
		routeBody.add(clear);
		refresh(routeBody);
	}

	private JPanel stat(String big, String what)
	{
		JPanel t = new JPanel(new GridLayout(2, 1));
		t.setBackground(Ui.CARD);
		t.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Ui.EDGE), BorderFactory.createEmptyBorder(4, 10, 4, 10)));
		t.add(Ui.label(big, Ui.title(), Ui.GOLD));
		t.add(Ui.label(what, Ui.small(), Ui.DIM));
		return t;
	}

	private JPanel levelTile(BufferedImage icon, String name, int have, int need, String why, String note)
	{
		JPanel t = new JPanel(new BorderLayout(6, 0));
		t.setBackground(Ui.CARD);
		t.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Ui.EDGE), BorderFactory.createEmptyBorder(4, 6, 4, 6)));
		t.setToolTipText(why != null ? "For " + why : null);
		JLabel i = new JLabel(icon != null ? new ImageIcon(icon) : null);
		t.add(i, BorderLayout.WEST);
		JPanel text = new JPanel(new GridLayout(note != null ? 3 : 2, 1));
		text.setOpaque(false);
		text.add(Ui.label(name, Ui.small(), Ui.DIM));
		text.add(Ui.label(have + "  →  " + need, Ui.heading(), Ui.TEXT));
		if (note != null)
		{
			text.add(Ui.label(note, Ui.small(), Ui.OK));
		}
		t.add(text, BorderLayout.CENTER);
		return t;
	}

	// ---- slayer ---------------------------------------------------------------------------------

	private JPanel taskSide()
	{
		taskModel.addElement(AUTO);
		taskModel.addElement(BLOCKS);
		taskModel.addElement(POINTS);
		new TreeMap<>(data.tasks).keySet().forEach(taskModel::addElement);
		List<String> allTasks = java.util.Collections.list(taskModel.elements());
		tasks.setCellRenderer(new DefaultListCellRenderer()
		{
			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus)
			{
				JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, sel, focus);
				String v = (String) value;
				l.setText(BLOCKS.equals(v) ? "<html><b>Block &amp; skip advice</b></html>" : POINTS.equals(v) ? "<html><b>Slayer points</b>"
					+ (account.slayerPoints != null ? " <font color='#958B7A'>" + account.slayerPoints + "</font>" : "") + "</html>" : AUTO.equals(v) ? "<html><b>Current task</b>" + (currentTask != null ? " <font color='#958B7A'>" + Ui.esc(currentTask) + "</font>" : "") + "</html>" : v);
				l.setFont(Ui.body());
				l.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
				l.setBackground(sel ? Ui.CARD_HI : Ui.CARD);
				l.setForeground(sel ? Ui.GOLD : Ui.TEXT);
				return l;
			}
		});
		tasks.setSelectedIndex(0);
		tasks.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && !listFiltering)
			{
				style = null;
				showSlayer();
			}
		});
		return sideList(searchBox(tasks, taskModel, allTasks, "Search Slayer tasks"), tasks);
	}

	private String selectedTask()
	{
		String v = tasks.getSelectedValue();
		return v == null || AUTO.equals(v) ? currentTask : v;
	}

	private JPanel bossSide()
	{
		new TreeMap<>(data.bosses).forEach((k, b) -> {
			if (!b.monsters.isEmpty())
			{
				bossModel.addElement(k);
			}
		});
		bossList.setCellRenderer(new DefaultListCellRenderer()
		{
			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus)
			{
				JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, sel, focus);
				l.setFont(Ui.body());
				l.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
				l.setBackground(sel ? Ui.CARD_HI : Ui.CARD);
				l.setForeground(sel ? Ui.GOLD : Ui.TEXT);
				return l;
			}
		});
		bossList.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && !listFiltering)
			{
				bossStyle = null;
				showBoss();
			}
		});
		List<String> allBosses = java.util.Collections.list(bossModel.elements());
		return sideList(searchBox(bossList, bossModel, allBosses, "Search bosses"), bossList);
	}

	private void showSlayer()
	{
		if (BLOCKS.equals(tasks.getSelectedValue()))
		{
			showBlocks();
			return;
		}
		if (POINTS.equals(tasks.getSelectedValue()))
		{
			showPoints();
			return;
		}
		String name = selectedTask();
		GameData.SlayerTask t = advisor.find(name);
		if (t == null)
		{
			slayerBody.removeAll();
			slayerBody.add(Ui.label(name == null ? "No Slayer task right now. Pick any task on the left to look it up."
				: name + " isn't in the bundled task data.", Ui.body(), Ui.DIM));
			refresh(slayerBody);
			return;
		}
		showCombat(slayerBody, t, false, name.equals(currentTask) && AUTO.equals(tasks.getSelectedValue()));
	}

	private String master = "Duradel";

	/** Which of a Slayer master's tasks to block and skip, for your account and gear. */
	private void showBlocks()
	{
		slayerBody.removeAll();
		JPanel head = Ui.row(10);
		head.add(Ui.label("Block & skip advice", Ui.title(), Ui.GOLD));
		head.add(Ui.link("Slayer rewards", Ui.wiki("Slayer Rewards"), Ui.small()));
		slayerBody.add(head);
		JPanel masters = new JPanel(new GridLayout(0, 5, 3, 3));
		masters.setOpaque(false);
		masters.setAlignmentX(Component.LEFT_ALIGNMENT);
		ButtonGroup mg = new ButtonGroup();
		for (String m : data.weights.keySet())
		{
			JToggleButton b = Osrs.toggle(m, null, m.equals(master));
			b.setFont(Ui.small());
			b.addActionListener(e -> {
				master = m;
				showBlocks();
			});
			mg.add(b);
			masters.add(b);
		}
		slayerBody.add(masters);
		slayerBody.add(Ui.gap(6));
		List<SlayerAdvisor.BlockRow> rows = advisor.blockAdvice(master, account, price, 6);
		slayerBody.add(Ui.text("Block the tasks you'd get often that are slowest for your gear; skip the next few when you get them. Speed is "
			+ "Slayer XP an hour from your own gear's DPS, counting fighting time only (no travel or banking). Chances are out of the tasks "
			+ master + " can give you now, counting the Slayer unlocks the game says you have.",
			Ui.small(), Ui.DIM));
		String last = "";
		JPanel card = null;
		for (SlayerAdvisor.BlockRow r : rows)
		{
			String group = "block".equals(r.verdict) ? "Block" : "skip".equals(r.verdict) ? "Skip when given"
				: !r.assignable ? "Not given to you yet" : r.xpHour != null ? "Keep" : "No estimate (no gear table on the Wiki)";
			if (!group.equals(last))
			{
				last = group;
				slayerBody.add(Ui.section(group));
				card = Ui.card("Block".equals(group) ? Ui.BAD : "Keep".equals(group) ? Ui.OK : Ui.EDGE);
				slayerBody.add(card);
			}
			JPanel line = Ui.row(8);
			if (r.known)
			{
				JLabel name = Ui.label(r.task, Ui.body(), Ui.TEXT);
				name.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
				name.setToolTipText("Open this task");
				Ui.onClick(name, () -> tasks.setSelectedValue(r.task, true));
				line.add(name);
			}
			else
			{
				line.add(Ui.label(r.task, Ui.body(), Ui.DIM));
			}
			line.add(Ui.label(r.assignable ? String.format(Locale.ENGLISH, "%.1f%%", r.chance * 100) : "weight " + r.weight, Ui.small(), Ui.GOLD));
			if (r.xpHour != null)
			{
				line.add(Ui.label(String.format(Locale.ENGLISH, "about %,d Slayer XP/h", Math.round(r.xpHour / 1000) * 1000), Ui.small(), Ui.DIM));
			}
			else if (r.assignable)
			{
				line.add(Ui.label(r.known ? "no estimate" : "no task data", Ui.small(), Ui.DIM));
			}
			if (r.why != null)
			{
				line.add(Ui.label(r.why, Ui.small(), Ui.BAD));
			}
			card.add(line);
		}
		refresh(slayerBody);
	}

	/** What to spend Slayer points on with a master, and how many tasks until each. */
	private void showPoints()
	{
		slayerBody.removeAll();
		JPanel head = Ui.row(10);
		head.add(Ui.label("Slayer points", Ui.title(), Ui.GOLD));
		head.add(Ui.link("Slayer rewards", Ui.wiki("Slayer Rewards"), Ui.small()));
		slayerBody.add(head);
		JPanel masters = new JPanel(new GridLayout(0, 5, 3, 3));
		masters.setOpaque(false);
		masters.setAlignmentX(Component.LEFT_ALIGNMENT);
		ButtonGroup mg = new ButtonGroup();
		for (String m : data.weights.keySet())
		{
			JToggleButton b = Osrs.toggle(m, null, m.equals(master));
			b.setFont(Ui.small());
			b.addActionListener(e -> {
				master = m;
				showPoints();
			});
			mg.add(b);
			masters.add(b);
		}
		slayerBody.add(masters);
		slayerBody.add(Ui.gap(6));
		SlayerAdvisor.PointsPlan p = advisor.pointsPlan(master, account, price);
		JPanel tiles = new JPanel(new GridLayout(1, 0, 6, 0));
		tiles.setOpaque(false);
		tiles.setAlignmentX(Component.LEFT_ALIGNMENT);
		tiles.add(stat(p.points != null ? NumberFormat.getIntegerInstance(Locale.ENGLISH).format(p.points) : "?", "points you have"));
		tiles.add(stat(p.streak != null ? String.valueOf(p.streak) : "?", "tasks in a row"));
		tiles.add(stat(p.perTask > 0 ? String.format(Locale.ENGLISH, "≈ %.1f", p.perTask) : "0", "points a task from " + master + ", with bonuses"));
		slayerBody.add(tiles);
		slayerBody.add(Ui.gap(4));
		slayerBody.add(Ui.text("Extensions first, for the tasks " + master + " gives you often that are fast with your gear (from block and skip advice); "
			+ "then the master's task unlocks, then the rest by cost. \"Tasks\" counts from your points and streak, buying the recommended ones in order. "
			+ (account.slayerRewardsKnown ? "A tick means you have it; rewards the plugin can't check have no mark." : "Log in to see which rewards you have."),
			Ui.small(), Ui.DIM));
		String last = "";
		JPanel card = null;
		for (SlayerAdvisor.PointsPick x : p.picks)
		{
			String group = "extend".equals(x.reward.kind) ? "Extend tasks" : x.why != null ? "Task unlocks" : "Other unlocks";
			if (!group.equals(last))
			{
				last = group;
				slayerBody.add(Ui.section(group));
				card = Ui.card(Ui.EDGE);
				slayerBody.add(card);
			}
			JPanel line = Ui.row(8);
			boolean owned = Boolean.TRUE.equals(x.owned);
			line.add(Ui.label((owned ? "✓ " : "") + x.reward.name, Ui.body(), owned ? Ui.OK : x.recommended ? Ui.GOLD : Ui.TEXT));
			line.add(Ui.chip(x.reward.cost + " pts", Ui.PARCHMENT, Ui.CARD_HI));
			if (!owned)
			{
				line.add(Ui.label(x.tasks == 0 ? "you can buy it now" : x.tasks < 0 ? "this master gives no points"
					: "in " + x.tasks + " task" + (x.tasks == 1 ? "" : "s"), Ui.small(), x.tasks == 0 && x.recommended ? Ui.OK : Ui.DIM));
			}
			if (x.why != null && "extend".equals(x.reward.kind))
			{
				line.add(Ui.label(x.why, Ui.small(), x.recommended ? Ui.OK : Ui.DIM));
			}
			JLabel info = Ui.label("ⓘ", Ui.small(), Ui.DIM);
			info.setToolTipText("<html><div style='width:320px'>" + Ui.esc(x.reward.notes) + "</div></html>");
			line.add(info);
			card.add(line);
		}
		refresh(slayerBody);
	}

	private void showBoss()
	{
		String name = bossList.getSelectedValue();
		GameData.Boss b = name == null ? null : data.bosses.get(name);
		if (b == null)
		{
			bossBody.removeAll();
			bossBody.add(Ui.label("Pick a boss on the left to see your gear for it, its DPS and kill time, and your best upgrades.", Ui.body(), Ui.DIM));
			refresh(bossBody);
			return;
		}
		showCombat(bossBody, advisor.asTask(b), true, false);
	}

	/** A Slayer task or a boss: the monster, your gear sets and their DPS, upgrades, and (for tasks) where to find them. */
	private void showCombat(JPanel slayerBody, GameData.SlayerTask t, boolean boss, boolean current)
	{
		slayerBody.removeAll();
		SlayerAdvisor.Advice ad = advisor.advise(t, account, boss ? bossStyle : style, config.gearBudget() * 1000L, price);

		JPanel head = Ui.row(10);
		head.add(Ui.label(t.name, Ui.title(), Ui.GOLD));
		if (current)
		{
			head.add(Ui.chip(taskArea != null ? "Your task · " + taskArea : "Your current task", Ui.OK, Ui.CARD_HI));
		}
		head.add(Ui.link(boss ? "Strategies" : "Task page", Ui.wiki(t.page), Ui.small()));
		if (boss)
		{
			Osrs.StoneButton plan = Osrs.button("Plan the route to it");
			plan.setFont(Ui.small());
			plan.addActionListener(e -> selectGoal(t.name));
			head.add(plan);
		}
		slayerBody.add(head);

		if (!ad.requirements.stream().allMatch(l -> l.met))
		{
			JPanel req = Ui.row(6);
			req.add(Ui.label(boss ? "To fight it:" : "To be assigned it:", Ui.small(), Ui.DIM));
			ad.requirements.forEach(l -> req.add(Ui.chip(l.text, l.met ? Ui.OK : Ui.BAD, Ui.CARD)));
			slayerBody.add(req);
		}

		if (ad.monster != null)
		{
			GameData.Monster m = ad.monster;
			JPanel card = Ui.card(Ui.GOLD);
			JPanel line = Ui.row(8);
			line.add(Ui.label(m.name, Ui.heading(), Ui.TEXT));
			if (m.combat != null)
			{
				line.add(Ui.chip("level " + m.combat, Ui.TEXT, Ui.CARD_HI));
			}
			if (m.hp != null)
			{
				line.add(Ui.chip(m.hp + " HP", Ui.TEXT, Ui.CARD_HI));
			}
			line.add(Ui.link("Monster page", Ui.wiki(m.page != null ? m.page : m.name), Ui.small()));
			card.add(line);
			JPanel tags = Ui.row(6);
			if (ad.weakestStyle != null)
			{
				tags.add(Ui.chip("Weakest to " + ad.weakestStyle, Ui.GOLD, Ui.CARD_HI));
			}
			if (ad.weakness != null)
			{
				tags.add(Ui.chip("Weak to " + ad.weakness, Ui.GOLD, Ui.CARD_HI));
			}
			if (ad.weaknessSpell != null)
			{
				tags.add(Ui.chip("Cast " + ad.weaknessSpell, Ui.PARCHMENT, Ui.CARD_HI));
			}
			m.attributes.forEach(a -> tags.add(Ui.chip(a, Ui.TEXT, Ui.CARD_HI)));
			if (!m.attackStyle.isEmpty())
			{
				tags.add(Ui.label("attacks with " + String.join(", ", m.attackStyle), Ui.small(), Ui.DIM));
			}
			card.add(tags);
			slayerBody.add(card);
		}

		if (ad.gear != null)
		{
			slayerBody.add(gearSection(t, ad, boss));
		}
		else
		{
			slayerBody.add(Ui.section("Gear"));
			slayerBody.add(Ui.label("The Wiki has no recommended gear table for this " + (boss ? "boss." : "task."), Ui.body(), Ui.DIM));
		}
		if (boss)
		{
			refresh(slayerBody);
			return;
		}

		slayerBody.add(Ui.section("Where to find them"));
		if (ad.places.isEmpty())
		{
			slayerBody.add(Ui.label("No locations in the data.", Ui.body(), Ui.DIM));
		}
		JPanel places = new JPanel(new GridLayout(0, 2, 8, 8));
		places.setOpaque(false);
		places.setAlignmentX(Component.LEFT_ALIGNMENT);
		for (SlayerAdvisor.Place p : ad.places)
		{
			places.add(placeCard(p, current));
		}
		slayerBody.add(places);
		refresh(slayerBody);
	}

	private JPanel gearSection(GameData.SlayerTask t, SlayerAdvisor.Advice ad, boolean boss)
	{
		Runnable again = boss ? this::showBoss : this::showSlayer;
		JPanel out = Ui.column();
		out.add(Ui.section("Gear"));
		JPanel controls = Ui.row(6);
		ButtonGroup styleGroup = new ButtonGroup();
		JPanel styleRow = Ui.row(4);
		for (GameData.GearStyle sg : t.styles)
		{
			JToggleButton b = Osrs.toggle(sg.style, icon(actions.skillIcon(styleSkill(sg.style))), sg.style.equals(ad.gear.style));
			b.addActionListener(e -> {
				if (boss)
				{
					bossStyle = sg.style;
				}
				else
				{
					style = sg.style;
				}
				again.run();
			});
			styleGroup.add(b);
			styleRow.add(b);
		}
		out.add(styleRow);
		ButtonGroup group = new ButtonGroup();
		String[] names = {"Yours", "Budget", "Best"};
		for (int i = 0; i < 3; i++)
		{
			final int ti = i;
			JToggleButton b = Osrs.toggle(names[i], null, tier == i);
			b.addActionListener(e -> {
				tier = ti;
				again.run();
			});
			group.add(b);
			controls.add(b);
		}
		if (!account.bankSeen)
		{
			controls.add(Ui.label("Open your bank once to fill in \"Yours\".", Ui.small(), Ui.DIM));
		}
		out.add(controls);

		JPanel body = new JPanel(new BorderLayout(16, 0));
		body.setOpaque(false);
		body.setAlignmentX(Component.LEFT_ALIGNMENT);
		body.add(equipmentGrid(ad), BorderLayout.WEST);
		body.add(setList(ad), BorderLayout.CENTER);
		out.add(Ui.gap(6));
		out.add(body);

		out.add(Ui.section("The three sets compared"));
		JPanel cmp = new JPanel(new GridLayout(1, 3, 8, 0));
		cmp.setOpaque(false);
		cmp.setAlignmentX(Component.LEFT_ALIGNMENT);
		for (int i = 0; i < ad.builds.size(); i++)
		{
			SlayerAdvisor.Build b = ad.builds.get(i);
			JPanel c = Ui.card(i == tier ? Ui.GOLD : Ui.EDGE);
			c.add(Ui.label(b.name, Ui.heading(), i == tier ? Ui.GOLD : Ui.TEXT));
			c.add(Ui.label(b.dps != null ? String.format(Locale.ENGLISH, "%.2f DPS", b.dps.dps) : "no estimate", Ui.title(), Ui.TEXT));
			if (b.dps != null)
			{
				c.add(Ui.label(String.format(Locale.ENGLISH, "max hit %d · %d%% accuracy", b.dps.maxHit, Math.round(b.dps.accuracy * 100)), Ui.small(), Ui.DIM));
				if (b.dps.ttk > 0)
				{
					c.add(Ui.label(String.format(Locale.ENGLISH, "about %.0fs a kill", b.dps.ttk), Ui.small(), Ui.DIM));
				}
			}
			String str = "Magic".equals(b.attackType) ? String.format(Locale.ENGLISH, "+%.0f%% magic damage", b.magicDamage) : "+" + b.strength + " strength";
			c.add(Ui.label("+" + b.attack + " " + (b.attackType == null ? "" : b.attackType.toLowerCase(Locale.ROOT)) + " · " + str, Ui.small(), Ui.DIM));
			if (i == 1)
			{
				c.add(Ui.label(account.ironman ? "Ironman: nothing is bought" : ad.budgetNoBetter ? "Nothing within " + Ui.gp(config.gearBudget() * 1000L) + " beats your gear"
					: "Upgrades: " + Ui.gp(ad.budgetSpent) + " of " + Ui.gp(config.gearBudget() * 1000L), Ui.small(), ad.budgetNoBetter ? Ui.OK : Ui.DIM));
			}
			final int ti = i;
			Ui.onClick(c, () -> {
				tier = ti;
				again.run();
			});
			cmp.add(c);
		}
		out.add(cmp);
		ad.builds.stream().filter(b -> b.dps != null).findFirst()
			.ifPresent(b -> out.add(Ui.label("<html>" + (boss ? "DPS (off task)" : "DPS on task") + ": " + b.dps.how + ", your levels" + (b.dps.effects.isEmpty() ? "" : ", with "
				+ String.join(", ", b.dps.effects)) + ". Special attacks and bolt effects aren't counted. Prayers and potions can be turned off"
				+ " in the settings.</html>", Ui.small(), Ui.DIM)));

		if (!ad.upgrades.isEmpty())
		{
			out.add(Ui.gap(6));
			out.add(Ui.section(boss ? "Upgrades for this boss" : "Upgrades for this task"));
			out.add(Ui.label("One item swapped into your set, best for each slot, by the DPS it adds here.", Ui.small(), Ui.DIM));
			long budget = config.gearBudget() * 1000L;
			List<SlayerAdvisor.Upgrade> cheap = new ArrayList<>();
			List<SlayerAdvisor.Upgrade> big = new ArrayList<>();
			ad.upgrades.forEach(u -> (u.owned || u.price < 0 || u.price <= budget ? cheap : big).add(u));
			List<Object> rows = new ArrayList<>();
			rows.add(account.ironman ? "Ironman: what you can get yourself" : "Within your " + Ui.gp(budget) + " budget, or yours already");
			if (cheap.isEmpty())
			{
				rows.add("Nothing in your budget adds DPS here.");
			}
			rows.addAll(cheap.subList(0, Math.min(5, cheap.size())));
			if (!big.isEmpty())
			{
				rows.add("Bigger upgrades");
				rows.addAll(big.subList(0, Math.min(4, big.size())));
			}
			for (Object o : rows)
			{
				if (o instanceof String)
				{
					out.add(Ui.label((String) o, Ui.body(), ((String) o).startsWith("Nothing") ? Ui.DIM : Ui.GOLD));
					continue;
				}
				SlayerAdvisor.Upgrade u = (SlayerAdvisor.Upgrade) o;
				JPanel row = Ui.card(u.needs.isEmpty() ? Ui.EDGE : Ui.BAD);
				JPanel line = Ui.row(8);
				line.add(itemLabel(u.item));
				line.add(Ui.label(u.item, Ui.body(), Ui.TEXT));
				line.add(Ui.chip(String.format(Locale.ENGLISH, "+%.2f DPS (+%.0f%%)", u.gain, 100 * u.gain / Math.max(0.01, u.dps - u.gain)), Ui.OK, Ui.CARD_HI));
				line.add(Ui.chip(u.owned ? "you own it" : u.price >= 0 ? "~" + Ui.gp(u.price) : u.source != null ? u.source : "from " + u.fromQuest,
					u.owned ? Ui.OK : Ui.PARCHMENT, Ui.CARD_HI));
				line.add(Ui.label(u.slot + (u.replaces != null ? ", replaces " + u.replaces : ""), Ui.small(), Ui.DIM));
				row.add(line);
				if (!u.needs.isEmpty())
				{
					row.add(Ui.label("Needs " + String.join(", ", u.needs), Ui.small(), Ui.BAD));
				}
				out.add(row);
				out.add(Ui.gap(3));
			}
		}

		if (!account.ironman && !ad.styles.isEmpty())
		{
			long budget = config.gearBudget() * 1000L;
			out.add(Ui.gap(6));
			out.add(Ui.section("Spend your " + Ui.gp(budget) + " budget"));
			JPanel holder = Ui.column();
			Osrs.StoneButton go = Osrs.button("Plan what to buy");
			go.setFont(Ui.small());
			go.setToolTipText("Upgrades in the order that adds the most DPS per coin, across every style this monster can be fought with");
			go.addActionListener(e -> {
				go.setEnabled(false);
				go.setText("Working it out…");
				new javax.swing.SwingWorker<SlayerAdvisor.SpendPlan, Void>()
				{
					@Override
					protected SlayerAdvisor.SpendPlan doInBackground()
					{
						return advisor.spend(t, account, budget, price);
					}

					@Override
					protected void done()
					{
						try
						{
							holder.removeAll();
							spendPlan(holder, get());
						}
						catch (Exception ex)
						{
							holder.add(Ui.label("Couldn't work out a plan.", Ui.small(), Ui.BAD));
						}
						holder.revalidate();
						holder.repaint();
					}
				}.execute();
			});
			JPanel r = Ui.row(6);
			r.add(go);
			r.add(Ui.label("Change the budget in the plugin's settings.", Ui.small(), Ui.DIM));
			holder.add(r);
			out.add(holder);
		}

		return out;
	}

	/** A budget plan: what to buy, in order, with the DPS each adds and the money left. */
	void spendPlan(JPanel holder, SlayerAdvisor.SpendPlan p)
	{
		if (p.picks.isEmpty())
		{
			holder.add(Ui.label("Nothing you can wear now adds DPS here within " + Ui.gp(p.budget) + ".", Ui.body(), Ui.DIM));
			return;
		}
		holder.add(Ui.label("Buy in this order (" + Ui.gp(p.spent) + " of " + Ui.gp(p.budget) + "). Each one is measured with the ones before it.", Ui.small(), Ui.DIM));
		int i = 1;
		for (SlayerAdvisor.SpendPick x : p.picks)
		{
			JPanel row = Ui.card(Ui.EDGE);
			JPanel line = Ui.row(8);
			line.add(Ui.label(i++ + ".", Ui.body(), Ui.DIM));
			line.add(itemLabel(x.upgrade.item));
			line.add(Ui.label(x.upgrade.item, Ui.body(), Ui.TEXT));
			line.add(Ui.chip("~" + Ui.gp(x.upgrade.price), Ui.PARCHMENT, Ui.CARD_HI));
			JLabel st = Ui.chip(x.style, Ui.GOLD, Ui.CARD_HI);
			BufferedImage ic = actions.skillIcon(styleSkill(x.style));
			if (ic != null)
			{
				st.setIcon(new ImageIcon(ic.getScaledInstance(14, 14, java.awt.Image.SCALE_SMOOTH)));
			}
			line.add(st);
			line.add(Ui.chip(String.format(Locale.ENGLISH, "%.2f → %.2f DPS", x.before, x.after), Ui.OK, Ui.CARD_HI));
			line.add(Ui.label(Ui.gp(x.left) + " left", Ui.small(), Ui.DIM));
			row.add(line);
			holder.add(row);
			holder.add(Ui.gap(3));
		}
	}

	/** The skill whose icon stands for a gear style, e.g. "Magic - Ice Barrage" → Magic. */
	private static String styleSkill(String style)
	{
		String s = style.toLowerCase(Locale.ROOT);
		return s.contains("mag") || s.contains("barrage") || s.contains("burst") ? "Magic"
			: s.contains("rang") || s.contains("bow") ? "Ranged"
			: s.contains("prayer") ? "Prayer" : s.contains("melee") ? "Attack" : "Combat";
	}

	private String itemFor(SlayerAdvisor.Slot s)
	{
		return tier == 0 ? s.yours : tier == 1 ? s.budget : s.bis;
	}

	private JPanel equipmentGrid(SlayerAdvisor.Advice ad)
	{
		JPanel wrap = new JPanel(new BorderLayout());
		wrap.setOpaque(false);
		wrap.add(EquipmentGrid.grid(ad, tier, this::itemIcon, price, 44), BorderLayout.NORTH);
		return wrap;
	}

	private JPanel setList(SlayerAdvisor.Advice ad)
	{
		JPanel list = Ui.column();
		list.setOpaque(false);
		for (SlayerAdvisor.Slot s : ad.slots)
		{
			String item = itemFor(s);
			JPanel row = Ui.row(6);
			JLabel slot = Ui.label(s.slot, Ui.small(), Ui.DIM);
			slot.setPreferredSize(new Dimension(54, 16));
			row.add(slot);
			row.add(Ui.label(item != null ? item : "–", Ui.body(), item == null ? Ui.DIM : account.owns(item) ? Ui.OK : Ui.TEXT));
			long p = item != null && !account.owns(item) ? price.applyAsLong(item) : -1;
			if (p > 0)
			{
				row.add(Ui.label(Ui.gp(p), Ui.small(), Ui.DIM));
			}
			if (item != null && account.owns(item))
			{
				JLabel owned = Ui.chip(s.yoursOffList && item.equals(s.yours) ? "owned · best by stats" : "owned", Ui.OK, Ui.CARD_HI);
				if (s.yoursOffList && item.equals(s.yours))
				{
					owned.setToolTipText("Not on the Wiki's gear list for this task: your best item for this slot by its bonuses.");
				}
				row.add(owned);
			}
			if (tier == 2 && !s.bisNeeds.isEmpty())
			{
				row.add(Ui.label("needs " + String.join(", ", s.bisNeeds), Ui.small(), Ui.BAD));
			}
			list.add(row);
		}
		return list;
	}

	private JPanel placeCard(SlayerAdvisor.Place p, boolean current)
	{
		GameData.Location l = p.loc;
		Color accent = p.access == SlayerAdvisor.Access.OPEN ? Ui.OK : p.access == SlayerAdvisor.Access.LOCKED ? Ui.BAD : Ui.DIM;
		JPanel card = Ui.card(accent);
		boolean assigned = current && taskArea != null && AdventureLogPanel.sameArea(l.name, taskArea);
		JLabel name = Ui.label((assigned ? "★ " : "") + l.name, Ui.heading(), assigned ? Ui.GOLD : Ui.TEXT);
		card.add(name);
		JPanel tags = Ui.row(4);
		if (l.amount != null)
		{
			tags.add(Ui.chip(l.amount + " spawns", Ui.TEXT, Ui.CARD_HI));
		}
		if (l.multi)
		{
			tags.add(Ui.chip("multi", Ui.TEXT, Ui.CARD_HI));
		}
		if (l.cannon)
		{
			tags.add(Ui.chip("cannon", Ui.TEXT, Ui.CARD_HI));
		}
		if (l.safespot)
		{
			tags.add(Ui.chip("safespot", Ui.TEXT, Ui.CARD_HI));
		}
		if (l.inWilderness())
		{
			tags.add(Ui.chip(l.wilderness.isNumber() ? "Wilderness " + l.wilderness.getAsInt() : "Wilderness", Ui.BAD, Ui.CARD_HI));
		}
		if (l.taskOnly)
		{
			tags.add(Ui.chip("task only", Ui.TEXT, Ui.CARD_HI));
		}
		card.add(tags);
		String state = p.access == SlayerAdvisor.Access.OPEN ? "You can get there" + (l.accessApprox ? " (judged from the nearest mapped spot)" : "")
			: p.access == SlayerAdvisor.Access.LOCKED ? "Needs " + String.join(", ", p.missing) : "Access not known";
		card.add(Ui.text(state, Ui.small(), accent));
		if (l.notes != null)
		{
			String n = l.notes.length() > 140 ? l.notes.substring(0, 137) + "…" : l.notes;
			javax.swing.JTextArea notes = Ui.text(n, Ui.small(), Ui.DIM);
			notes.setToolTipText("<html><div style='width:300px'>" + Ui.esc(l.notes) + "</div></html>");
			card.add(notes);
		}
		int[] pin = AdventureLogPanel.centre(l);
		if (pin != null)
		{
			JLabel path = Ui.link("Show path", "", Ui.small());
			path.setToolTipText("Uses the Shortest Path plugin, if installed");
			for (java.awt.event.MouseListener ml : path.getMouseListeners())
			{
				path.removeMouseListener(ml);
			}
			Ui.onClick(path, () -> actions.pathTo(pin[0], pin[1], l.plane));
			card.add(path);
		}
		return card;
	}

	// ---- updates --------------------------------------------------------------------------------

	private void refresh(JPanel p)
	{
		p.revalidate();
		p.repaint();
	}

	/** Called with each fresh account snapshot. */
	public void update(Account a, String task, String area)
	{
		account = a;
		readyCache.clear();
		closest = null;
		suggested = null;
		boolean taskChanged = task != null ? !task.equals(currentTask) : currentTask != null;
		currentTask = task;
		taskArea = area;
		int total = a.levels.values().stream().mapToInt(Integer::intValue).sum();
		accountLine.setText(a.levels.isEmpty() ? "Log in to check routes against your account"
			: "Total " + total + "   ·   Combat " + Planner.combatLevel(a) + (a.qp != null ? "   ·   " + a.qp + " QP" : "")
			+ (task != null ? "   ·   Task: " + task : ""));
		if (!isShowing() && !forceRedraw)
		{
			return;
		}
		goals.repaint();
		if ("closest".equals(category) || "suggested".equals(category))
		{
			goalsChanged(); // the order changes with the account
		}
		else
		{
			showRoute();
		}
		if (taskChanged || AUTO.equals(tasks.getSelectedValue()))
		{
			tasks.repaint();
		}
		showSlayer();
		showBoss();
	}

	/** Show a tab (0 route planner, 1 Slayer, 2 Bosses), redrawn with the latest account. */
	public void showTab(int tab)
	{
		tabs.select(tab);
		showRoute();
		showSlayer();
		showBoss();
	}

	/** Put this view in its own window. */
	public static JFrame frame(AdventureLogView view, Image icon)
	{
		JFrame f = new JFrame("Adventure Log");
		if (icon != null)
		{
			f.setIconImage(icon);
		}
		f.setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
		f.setMinimumSize(new Dimension(760, 520));
		f.setSize(1040, 740);
		f.setContentPane(view);
		f.setLocationByPlatform(true);
		return f;
	}
}
