package com.adventurelog.ui;

import com.adventurelog.AdventureLogConfig;
import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.Planner;
import com.adventurelog.plan.Route;
import com.adventurelog.slayer.DpsCalcLink;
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
	private static final String[][] GRID = {
		{null, "head", null},
		{"cape", "neck", "ammo"},
		{"weapon", "body", "shield"},
		{null, "legs", null},
		{"hands", "feet", "ring"}};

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
	private final JPanel routeBody = Ui.column();
	private final DefaultListModel<String> taskModel = new DefaultListModel<>();
	private final JList<String> tasks = new JList<>(taskModel);
	private final JPanel slayerBody = Ui.column();
	private final Osrs.Tabs tabs = new Osrs.Tabs();
	private final Map<String, ImageIcon> iconCache = new HashMap<>();
	/** Whether each goal is already within reach, worked out once per account update. */
	private final Map<Goal, Boolean> readyCache = new HashMap<>();
	private String category = "all";
	/** Told which goal is picked, so the plugin can remember it. */
	public java.util.function.Consumer<String> onGoal = g -> { };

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

		tabs.addTab("Route planner", icon(actions.itemImage("Quest point cape", tabs::repaint)), split(goalSide(), routeBody));
		tabs.addTab("Slayer", icon(actions.skillIcon("Slayer")), split(taskSide(), slayerBody));
		add(tabs, BorderLayout.CENTER);
		showRoute();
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
		data.items.forEach((k, it) -> {
			if (!it.materialOnly && (!it.recipes.isEmpty() || !it.drops.isEmpty()))
			{
				allGoals.add(new Goal("item", k, k));
			}
		});
		// items a quest unlocks for wearing are goals too (e.g. the dragon scimitar)
		java.util.Set<String> listed = new java.util.HashSet<>();
		allGoals.forEach(g -> listed.add(g.name));
		data.wearQuests.keySet().forEach(n -> {
			if (listed.add(n))
			{
				allGoals.add(new Goal("item", n, n));
			}
		});
		allGoals.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
		search.setToolTipText("Search quests, diaries, bosses and items");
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
				boolean ok = !account.levels.isEmpty() && ready(g);
				l.setText("<html>" + Ui.esc(g.name) + " <font color='#958B7A'>" + g.kind + "</font>"
					+ (account.levels.isEmpty() ? "" : ok ? " <font color='#6FCF6F'>· Ready</font>" : " <font color='#C0604F'>· Locked</font>") + "</html>");
				l.setFont(Ui.body());
				l.setIcon("item".equals(g.kind) ? itemIcon(g.key, goals::repaint) : null);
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
		JPanel cats = new JPanel(new GridLayout(1, 0, 2, 0));
		cats.setOpaque(false);
		ButtonGroup cg = new ButtonGroup();
		String[][] kinds = {{"all", "All"}, {"quest", "Quests"}, {"boss", "Bosses"}, {"item", "Items"}, {"diary", "Diaries"}};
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
		return "boss".equals(g.kind) ? planner.planBoss(g.key, account, price)
			: "item".equals(g.kind) ? planner.planItem(g.key, account, price) : planner.planQuest(g.key, account, price);
	}

	private static boolean met(Route r)
	{
		return r.todo().isEmpty() && r.skills.stream().allMatch(Route.SkillNeed::met) && (r.qp == null || r.qp.met())
			&& (r.combat == null || r.combat.met()) && r.others.stream().allMatch(o -> o.met || !o.blocking)
			&& r.steps.isEmpty() && r.kills.isEmpty();
	}

	private boolean ready(Goal g)
	{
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
		for (Goal g : allGoals)
		{
			if (goalModel.size() >= 300)
			{
				break;
			}
			if (("all".equals(category) || category.equals(g.kind)) && (q.isEmpty() || g.name.toLowerCase(Locale.ROOT).contains(q)))
			{
				goalModel.addElement(g);
			}
		}
	}

	/** Pick a goal from outside (e.g. the sidebar). */
	public void selectGoal(String name)
	{
		search.setText(name);
		if (!goalModel.isEmpty())
		{
			goals.setSelectedIndex(0);
		}
		tabs.select(0);
	}

	private void showRoute()
	{
		routeBody.removeAll();
		Goal g = goals.getSelectedValue();
		if (g == null)
		{
			routeBody.add(Ui.label("Pick a goal on the left to see the route to it.", Ui.body(), Ui.DIM));
			refresh(routeBody);
			return;
		}
		onGoal.accept(g.name);
		Route r = plan(g);

		JPanel head = Ui.row(8);
		if ("item".equals(g.kind))
		{
			head.add(itemLabel(g.key));
		}
		head.add(Ui.label(r.goal, Ui.title(), Ui.GOLD));
		head.add(Ui.link("Wiki", Ui.wiki(r.goal), Ui.small()));
		routeBody.add(head);

		List<Route.QuestStep> todo = r.todo();
		boolean met = met(r);
		Route.QpPlan qpPlan = planner.planQuestPoints(r, account, price);
		Route.XpPlan xpPlan = planner.planXpQuests(r, account, price, qpPlan);
		routeBody.add(summary(r, todo, qpPlan));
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
		JPanel next = Ui.card(met ? Ui.OK : Ui.GOLD);
		next.setBackground(Ui.CARD_HI);
		if (met)
		{
			next.add(Ui.label("You meet every requirement.", Ui.heading(), Ui.OK));
		}
		else if (r.next != null || qpPlan != null && qpPlan.quests.stream().anyMatch(q -> q.ready))
		{
			Route.QuestStep n = r.next != null ? r.next : qpPlan.quests.stream().filter(q -> q.ready).findFirst().get();
			next.add(Ui.label(r.next != null ? "Next step" : "Next step: earn quest points", Ui.small(), Ui.DIM));
			JPanel line = Ui.row(6);
			line.add(Ui.link(n.name, Ui.wiki(n.name), Ui.heading()));
			if (n.startOnly)
			{
				line.add(Ui.chip("start it", Ui.PARCHMENT, Ui.CARD));
			}
			next.add(line);
		}
		else if (r.skills.stream().anyMatch(sk -> !sk.met()))
		{
			next.add(Ui.label("Train the skills below before the next quest.", Ui.heading(), Ui.PARCHMENT));
		}
		else
		{
			next.add(Ui.label("Nothing on this route can be started yet; see what's missing below.", Ui.heading(), Ui.PARCHMENT));
		}
		routeBody.add(next);

		List<Route.SkillNeed> skills = new ArrayList<>();
		r.skills.forEach(s -> {
			if (!s.met())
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
				String note = s.fromQuests() > 0 ? s.level + " with quest XP" : null;
				JPanel tile = levelTile(actions.skillIcon(s.skill), s.skill, s.have, s.train, String.join(", ", s.why), note);
				if (!s.helpedBy.isEmpty())
				{
					tile.setToolTipText("<html>For " + Ui.esc(String.join(", ", s.why)) + "<br>Train to " + s.train + "; the XP from "
						+ Ui.esc(String.join(", ", s.helpedBy)) + " takes you to " + s.level + ".</html>");
				}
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
		List<String> covered = new ArrayList<>();
		r.skills.stream().filter(sk -> sk.met() && sk.have < sk.level)
			.forEach(sk -> covered.add(sk.level + " " + sk.skill + " (" + String.join(", ", sk.helpedBy) + ")"));
		if (!covered.isEmpty())
		{
			routeBody.add(Ui.gap(4));
			routeBody.add(Ui.text("Quest XP on the route covers: " + String.join("; ", covered) + ".", Ui.small(), Ui.OK));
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
			routeBody.add(t);
		}

		if (xpPlan != null)
		{
			routeBody.add(xpSection(r, xpPlan));
		}
		if (qpPlan != null && !qpPlan.quests.isEmpty())
		{
			routeBody.add(qpSection(r, qpPlan));
		}
		else if (qpPlan != null && !qpPlan.enough())
		{
			routeBody.add(Ui.section("Quest points"));
			routeBody.add(Ui.label("No quests you can do are left to earn the " + qpPlan.need + " quest points.", Ui.body(), Ui.BAD));
		}

		if (!r.quests.isEmpty())
		{
			int doneN = r.quests.size() - todo.size();
			routeBody.add(Ui.section("Quests in order (" + todo.size() + " left" + (doneN > 0 ? ", " + doneN + " done" : "") + ")"));
			int i = 1;
			for (Route.QuestStep q : r.quests)
			{
				if (q.done)
				{
					JPanel row = Ui.card(new Color(0x2F4A2F));
					JPanel line = Ui.row(6);
					line.add(Ui.label("✓", Ui.body(), Ui.OK));
					line.add(Ui.label(q.name, Ui.body(), Ui.DIM));
					row.add(line);
					routeBody.add(row);
					routeBody.add(Ui.gap(3));
					continue;
				}
				JPanel row = Ui.card(q.ready ? Ui.OK : Ui.EDGE);
				JPanel line = Ui.row(6);
				line.add(Ui.label(i++ + ".", Ui.body(), Ui.DIM));
				line.add(Ui.link(q.name, Ui.wiki(q.name), Ui.body()));
				if (q.startOnly)
				{
					line.add(Ui.chip("start", Ui.PARCHMENT, Ui.CARD_HI));
				}
				if (q.unlocks != null)
				{
					line.add(Ui.chip("unlocks " + q.unlocks, Ui.PARCHMENT, Ui.CARD_HI));
				}
				if (q.ready)
				{
					line.add(Ui.chip("ready", Ui.OK, Ui.CARD_HI));
				}
				row.add(line);
				if (!q.ready && !q.missing.isEmpty())
				{
					row.add(Ui.text("Needs " + String.join(", ", q.missing), Ui.small(), Ui.DIM));
				}
				routeBody.add(row);
				routeBody.add(Ui.gap(3));
			}
		}

		if (!r.kills.isEmpty() && !"boss".equals(g.kind))
		{
			routeBody.add(Ui.section("Bosses to kill"));
			JPanel row = Ui.row(6);
			r.kills.forEach(k -> row.add(Ui.chip(k, Ui.TEXT, Ui.CARD)));
			routeBody.add(row);
		}

		if (!r.steps.isEmpty())
		{
			routeBody.add(Ui.section("Items"));
			for (Route.ItemStep s : r.steps)
			{
				JPanel row = Ui.card(account.owns(s.item) ? Ui.OK : Ui.EDGE);
				JPanel line = Ui.row(8);
				line.add(itemLabel(s.item));
				line.add(Ui.chip(s.how.substring(0, 1).toUpperCase(Locale.ROOT) + s.how.substring(1), Ui.PARCHMENT, Ui.CARD_HI));
				line.add(Ui.label((s.qty > 1 ? s.qty + " × " : "") + s.item, Ui.body(), Ui.TEXT));
				if (s.from != null)
				{
					line.add(Ui.label("from " + s.from, Ui.body(), Ui.DIM));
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

	/** The prototype's summary: quests left, levels to train, bosses to kill and how far along the route you are. */
	/** Quests off the route whose XP rewards replace some of the training. */
	private JPanel xpSection(Route r, Route.XpPlan p)
	{
		JPanel out = Ui.column();
		out.add(Ui.section("Quests that cut the training (" + p.quests.size() + ")"));
		List<String> after = new ArrayList<>();
		for (Route.SkillNeed sk : r.skills)
		{
			Integer t = p.trainAfter.get(sk.skill);
			if (t != null && t < sk.train)
			{
				after.add(sk.skill + " " + sk.train + " → " + (t <= sk.have ? "none" : String.valueOf(t)));
			}
		}
		out.add(Ui.text("Quicker than grinding: their XP rewards mean training less. With them, train " + String.join(", ", after) + ".",
			Ui.small(), Ui.DIM));
		out.add(Ui.gap(4));
		for (Route.XpQuest xq : p.quests)
		{
			Route.QuestStep q = xq.quest();
			JPanel row = Ui.card(xq.chain.get(0).ready ? Ui.OK : Ui.EDGE);
			JPanel line = Ui.row(6);
			line.add(Ui.link(q.name, Ui.wiki(q.name), Ui.body()));
			xq.gives.forEach((skill, x) -> line.add(Ui.chip("+" + NumberFormat.getIntegerInstance(Locale.ENGLISH).format(Math.round(x)) + " " + skill, Ui.OK, Ui.CARD_HI)));
			if (xq.alsoForQp)
			{
				line.add(Ui.chip("also for quest points", Ui.GOLD, Ui.CARD_HI));
			}
			row.add(line);
			if (xq.chain.size() > 1)
			{
				List<String> first = new ArrayList<>();
				xq.chain.subList(0, xq.chain.size() - 1).forEach(c -> first.add(c.name));
				row.add(Ui.text("Do first: " + String.join(", ", first), Ui.small(), Ui.DIM));
			}
			else if (!q.ready && !q.missing.isEmpty())
			{
				row.add(Ui.text("Needs " + String.join(", ", q.missing), Ui.small(), Ui.DIM));
			}
			out.add(row);
			out.add(Ui.gap(3));
		}
		return out;
	}

	/** The quests picked to earn the quest points the route needs. */
	private JPanel qpSection(Route r, Route.QpPlan p)
	{
		JPanel out = Ui.column();
		out.add(Ui.section("Quests for quest points (" + p.quests.size() + ")"));
		String from = p.base > r.qp.have ? "The quests on the route give you " + p.base + " quest points. " : "";
		out.add(Ui.text(from + (p.enough()
			? "Fit these in before " + r.qp.why + ": they bring you to " + (p.base + p.gain) + " of the " + p.need + " needed. "
			+ "Picked for the most quest points for the least effort; a few need quests from the route first."
			: "These bring you to " + (p.base + p.gain) + " of " + p.need + ": not enough on their own"
			+ (Boolean.FALSE.equals(account.members) ? ". The rest need a members account." : ".")),
			Ui.small(), p.enough() ? Ui.DIM : Ui.BAD));
		if (!p.skills.isEmpty())
		{
			JPanel row = Ui.row(6);
			row.add(Ui.label("They need:", Ui.small(), Ui.DIM));
			p.skills.forEach(sk -> row.add(Ui.chip(sk.train + " " + sk.skill, Ui.TEXT, Ui.CARD)));
			out.add(row);
		}
		out.add(Ui.gap(4));
		int i = 1;
		for (Route.QuestStep q : p.quests)
		{
			GameData.Quest gq = data.quests.get(q.key);
			JPanel row = Ui.card(q.ready ? Ui.OK : Ui.EDGE);
			JPanel line = Ui.row(6);
			line.add(Ui.label(i++ + ".", Ui.body(), Ui.DIM));
			line.add(Ui.link(q.name, Ui.wiki(q.name), Ui.body()));
			line.add(Ui.chip("+" + gq.qpReward + " QP", Ui.GOLD, Ui.CARD_HI));
			if (gq.difficulty != null)
			{
				line.add(Ui.label(gq.difficulty, Ui.small(), Ui.DIM));
			}
			if (q.ready)
			{
				line.add(Ui.chip("ready", Ui.OK, Ui.CARD_HI));
			}
			row.add(line);
			if (!q.ready && !q.missing.isEmpty())
			{
				row.add(Ui.text("Needs " + String.join(", ", q.missing), Ui.small(), Ui.DIM));
			}
			out.add(row);
			out.add(Ui.gap(3));
		}
		return out;
	}

	private JPanel summary(Route r, List<Route.QuestStep> todo, Route.QpPlan qp)
	{
		long levelsLeft = r.skills.stream().filter(sk -> !sk.met()).count();
		int total = r.quests.size() + r.skills.size() + r.steps.size();
		int got = r.quests.size() - todo.size() + (int) (r.skills.size() - levelsLeft)
			+ (int) r.steps.stream().filter(st -> account.owns(st.item)).count();
		int pct = total == 0 ? 100 : Math.round(got * 100f / total);
		JPanel out = Ui.column();
		JPanel tiles = new JPanel(new GridLayout(1, 0, 8, 0));
		tiles.setOpaque(false);
		tiles.setAlignmentX(Component.LEFT_ALIGNMENT);
		tiles.add(stat(String.valueOf(todo.size()), todo.size() == 1 ? "quest left" : "quests left"));
		tiles.add(stat(String.valueOf(levelsLeft), levelsLeft == 1 ? "level to train" : "levels to train"));
		if (qp != null && !qp.quests.isEmpty())
		{
			tiles.add(stat(String.valueOf(qp.quests.size()), "quests for quest points"));
		}
		if (!r.kills.isEmpty())
		{
			tiles.add(stat(String.valueOf(r.kills.size()), r.kills.size() == 1 ? "boss to kill" : "bosses to kill"));
		}
		tiles.add(stat(pct + "%", "of the way there"));
		out.add(tiles);
		out.add(Ui.gap(6));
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
		bar.setToolTipText(pct + "% of the quests, levels and items on this route are done");
		out.add(bar);
		out.add(Ui.gap(8));
		return out;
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
		new TreeMap<>(data.tasks).keySet().forEach(taskModel::addElement);
		tasks.setCellRenderer(new DefaultListCellRenderer()
		{
			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean focus)
			{
				JLabel l = (JLabel) super.getListCellRendererComponent(list, value, index, sel, focus);
				String v = (String) value;
				l.setText(AUTO.equals(v) ? "<html><b>Current task</b>" + (currentTask != null ? " <font color='#958B7A'>" + Ui.esc(currentTask) + "</font>" : "") + "</html>" : v);
				l.setFont(Ui.body());
				l.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
				l.setBackground(sel ? Ui.CARD_HI : Ui.CARD);
				l.setForeground(sel ? Ui.GOLD : Ui.TEXT);
				return l;
			}
		});
		tasks.setSelectedIndex(0);
		tasks.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting())
			{
				style = null;
				showSlayer();
			}
		});
		return sideList(null, tasks);
	}

	private String selectedTask()
	{
		String v = tasks.getSelectedValue();
		return v == null || AUTO.equals(v) ? currentTask : v;
	}

	private void showSlayer()
	{
		slayerBody.removeAll();
		String name = selectedTask();
		GameData.SlayerTask t = advisor.find(name);
		if (t == null)
		{
			slayerBody.add(Ui.label(name == null ? "No Slayer task right now. Pick any task on the left to look it up."
				: name + " isn't in the bundled task data.", Ui.body(), Ui.DIM));
			refresh(slayerBody);
			return;
		}
		SlayerAdvisor.Advice ad = advisor.advise(t, account, style, config.gearBudget() * 1000L, price);
		boolean current = name.equals(currentTask) && AUTO.equals(tasks.getSelectedValue());

		JPanel head = Ui.row(10);
		head.add(Ui.label(t.name, Ui.title(), Ui.GOLD));
		if (current)
		{
			head.add(Ui.chip(taskArea != null ? "Your task · " + taskArea : "Your current task", Ui.OK, Ui.CARD_HI));
		}
		head.add(Ui.link("Task page", Ui.wiki(t.page), Ui.small()));
		slayerBody.add(head);

		if (!ad.requirements.stream().allMatch(l -> l.met))
		{
			JPanel req = Ui.row(6);
			req.add(Ui.label("To be assigned it:", Ui.small(), Ui.DIM));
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
			slayerBody.add(gearSection(t, ad));
		}
		else
		{
			slayerBody.add(Ui.section("Gear"));
			slayerBody.add(Ui.label("The Wiki has no recommended gear table for this task.", Ui.body(), Ui.DIM));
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

	private JPanel gearSection(GameData.SlayerTask t, SlayerAdvisor.Advice ad)
	{
		JPanel out = Ui.column();
		out.add(Ui.section("Gear"));
		JPanel controls = Ui.row(6);
		ButtonGroup styleGroup = new ButtonGroup();
		JPanel styleRow = Ui.row(4);
		for (GameData.GearStyle sg : t.styles)
		{
			JToggleButton b = Osrs.toggle(sg.style, icon(actions.skillIcon(styleSkill(sg.style))), sg.style.equals(ad.gear.style));
			b.addActionListener(e -> {
				style = sg.style;
				showSlayer();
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
				showSlayer();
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
			}
			String str = "Magic".equals(b.attackType) ? String.format(Locale.ENGLISH, "+%.0f%% magic damage", b.magicDamage) : "+" + b.strength + " strength";
			c.add(Ui.label("+" + b.attack + " " + (b.attackType == null ? "" : b.attackType.toLowerCase(Locale.ROOT)) + " · " + str, Ui.small(), Ui.DIM));
			if (i == 1)
			{
				c.add(Ui.label("Upgrades: " + Ui.gp(ad.budgetSpent) + " of " + Ui.gp(config.gearBudget() * 1000L), Ui.small(), Ui.DIM));
			}
			final int ti = i;
			Ui.onClick(c, () -> {
				tier = ti;
				showSlayer();
			});
			cmp.add(c);
		}
		out.add(cmp);
		ad.builds.stream().filter(b -> b.dps != null).findFirst()
			.ifPresent(b -> out.add(Ui.label("Rough DPS on task: " + b.dps.how + ", your levels, no potions or prayers. Counts the Slayer helmet"
				+ " and salve amulet, not other effects.", Ui.small(), Ui.DIM)));

		JPanel links = Ui.row(12);
		String calcUrl = "https://tools.runescape.wiki/osrs-dps/" + (ad.monster != null && ad.monster.npcId != null ? "?monster=" + ad.monster.npcId : "");
		links.add(Ui.link("Wiki DPS calculator", calcUrl, Ui.body()));
		if (config.sendToDpsCalculator())
		{
			com.google.gson.JsonObject payload = DpsCalcLink.payload(ad, account, data);
			if (payload != null)
			{
				JToggleButton send = Osrs.button("Open these sets in the DPS calculator");
				send.setToolTipText("Sends the three sets, your combat levels and the monster to the Wiki calculator's server");
				send.addActionListener(e -> actions.openInCalculator(payload));
				links.add(send);
			}
		}
		out.add(links);
		return out;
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
		Map<String, SlayerAdvisor.Slot> bySlot = new HashMap<>();
		ad.slots.forEach(s -> bySlot.put(s.slot, s));
		JPanel grid = new JPanel(new GridBagLayout());
		grid.setBackground(new Color(0x3E3529));
		grid.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Ui.EDGE, 2), BorderFactory.createEmptyBorder(8, 8, 8, 8)));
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
					blank.setPreferredSize(new Dimension(44, 44));
					grid.add(blank, c);
					continue;
				}
				grid.add(slotBox(slot, bySlot.get(slot)), c);
			}
		}
		JPanel wrap = new JPanel(new BorderLayout());
		wrap.setOpaque(false);
		wrap.add(grid, BorderLayout.NORTH);
		return wrap;
	}

	private JPanel slotBox(String slot, SlayerAdvisor.Slot s)
	{
		JPanel box = new JPanel(new BorderLayout());
		box.setPreferredSize(new Dimension(44, 44));
		box.setBackground(new Color(0x2A241C));
		String item = s == null ? null : itemFor(s);
		boolean locked = s != null && tier == 2 && !s.bisNeeds.isEmpty();
		box.setBorder(BorderFactory.createLineBorder(locked ? Ui.BAD : item != null ? Ui.EDGE : new Color(0x342D24)));
		JLabel l = itemLabel(item);
		if (item == null)
		{
			l.setText(slot.substring(0, 1).toUpperCase(Locale.ROOT) + slot.substring(1, Math.min(4, slot.length())));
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
		box.setToolTipText(tooltip(slot, s, item));
		if (item != null)
		{
			Ui.onClick(box, () -> LinkBrowser.browse(Ui.wiki(item)));
		}
		return box;
	}

	private String tooltip(String slot, SlayerAdvisor.Slot s, String item)
	{
		if (s == null)
		{
			return slot + ": nothing recommended";
		}
		StringBuilder b = new StringBuilder("<html><b>").append(Ui.esc(item != null ? item : "Nothing")).append("</b> <i>").append(slot).append("</i>");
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
		return b.append("</html>").toString();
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
				row.add(Ui.chip("owned", Ui.OK, Ui.CARD_HI));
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
		showRoute();
		if (taskChanged || AUTO.equals(tasks.getSelectedValue()))
		{
			tasks.repaint();
		}
		showSlayer();
	}

	/** Show a tab (0 route planner, 1 Slayer), redrawn with the latest account. */
	public void showTab(int tab)
	{
		tabs.select(tab);
		showRoute();
		showSlayer();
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
