package com.adventurelog.ui;

import com.adventurelog.AdventureLogConfig;
import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.Planner;
import com.adventurelog.plan.Route;
import com.adventurelog.slayer.SlayerAdvisor;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToLongFunction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JEditorPane;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.util.LinkBrowser;

/** Sidebar: a goal planner tab and a Slayer tab. Only touched on the Swing thread. */
public class AdventureLogPanel extends PluginPanel
{
	private static final String WIKI = "https://oldschool.runescape.wiki/w/";
	private static final String AUTO = "Current task";
	private static final int MAX_RESULTS = 200;

	private final GameData data;
	private final Planner planner;
	private final SlayerAdvisor advisor;
	private final AdventureLogConfig config;
	private final ToLongFunction<String> price;
	private final PanelActions actions;

	private final JTextField search = new JTextField();
	private final DefaultListModel<Goal> goalModel = new DefaultListModel<>();
	private final JList<Goal> goals = new JList<>(goalModel);
	private final JEditorPane planPane = html();
	private final JEditorPane minePane = html();
	/** The page being drawn: the Goals tab's, or My goals' while that tab draws. */
	private JEditorPane route = planPane;
	private final Osrs.Tabs tabs = new Osrs.Tabs();
	private final JTextField taskSearch = new JTextField();
	private final DefaultListModel<String> taskModel = new DefaultListModel<>();
	private final JList<String> taskList = new JList<>(taskModel);
	private final JPanel styleRow = new JPanel(new GridLayout(0, 2, 3, 3));
	/** The gear style picked on the Slayer tab, or null for the suggested one. */
	private String style;
	private final JEditorPane slayer = html();
	/** The Slayer tab below the equipment block: notes and upgrades. */
	private final JEditorPane slayerBottom = html();
	/** The gear set laid out like the Worn Equipment tab, with Yours / Budget / Best and each set's DPS. */
	private final JPanel gearBox = new JPanel();
	private JScrollPane slayerScroll;
	private int gearTier;
	private final Map<String, javax.swing.ImageIcon> iconCache = new HashMap<>();
	private final List<Goal> allGoals = new ArrayList<>();

	private Account account = new Account();
	/** The shown route's steps as text, for the copy link. */
	private String copyText = "";
	private String currentTask;
	private String taskArea;
	private String shownKey = "";
	private boolean filling;

	public AdventureLogPanel(GameData data, Planner planner, SlayerAdvisor advisor, AdventureLogConfig config, ToLongFunction<String> price,
		PanelActions actions)
	{
		super(false);
		this.actions = actions;
		for (JEditorPane rp : new JEditorPane[]{planPane, minePane})
		{
			rp.addHyperlinkListener(this::routeLink);
		}
		for (JEditorPane pane : new JEditorPane[]{slayer, slayerBottom})
		{
			pane.addHyperlinkListener(e -> {
				if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getDescription() != null && e.getDescription().startsWith("path:"))
				{
					String[] p = e.getDescription().substring(5).split(",");
					actions.pathTo(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
				}
			});
		}
		this.data = data;
		this.planner = planner;
		this.advisor = advisor;
		this.config = config;
		this.price = price;
		// the same look as the pop-out window: stone tabs and buttons, dark cards, the game's fonts
		setLayout(new BorderLayout(0, 6));
		setBackground(Ui.BG);
		setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

		buildGoals();
		JPanel goalTab = new JPanel(new BorderLayout(0, 6));
		goalTab.setOpaque(false);
		goalTab.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
		search.setToolTipText("Search quests, bosses, items and diaries");
		Osrs.field(search);
		goals.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		goals.setVisibleRowCount(7);
		listLook(goals);
		JScrollPane goalScroll = Osrs.scroll(new JScrollPane(goals));
		goalScroll.setPreferredSize(new Dimension(0, 140));
		JPanel top = new JPanel(new BorderLayout(0, 4));
		top.setOpaque(false);
		top.add(search, BorderLayout.NORTH);
		top.add(goalScroll, BorderLayout.CENTER);
		goalTab.add(top, BorderLayout.NORTH);
		goalTab.add(Osrs.scroll(new JScrollPane(planPane)), BorderLayout.CENTER);

		JPanel slayerTab = new JPanel(new BorderLayout(0, 6));
		slayerTab.setOpaque(false);
		slayerTab.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
		taskSearch.setToolTipText("Search Slayer tasks");
		Osrs.field(taskSearch);
		fillTasks();
		taskList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		taskList.setVisibleRowCount(5);
		listLook(taskList);
		taskList.setSelectedIndex(0);
		JScrollPane taskScroll = Osrs.scroll(new JScrollPane(taskList));
		taskScroll.setPreferredSize(new Dimension(0, 100));
		styleRow.setOpaque(false);
		JPanel picks = new JPanel(new BorderLayout(0, 4));
		picks.setOpaque(false);
		picks.add(taskSearch, BorderLayout.NORTH);
		picks.add(taskScroll, BorderLayout.CENTER);
		picks.add(styleRow, BorderLayout.SOUTH);
		slayerTab.add(picks, BorderLayout.NORTH);
		JPanel slayerBody = new TrackWidth();
		slayerBody.setLayout(new javax.swing.BoxLayout(slayerBody, javax.swing.BoxLayout.Y_AXIS));
		slayerBody.setBackground(Ui.BG);
		gearBox.setLayout(new javax.swing.BoxLayout(gearBox, javax.swing.BoxLayout.Y_AXIS));
		gearBox.setOpaque(false);
		gearBox.setBorder(BorderFactory.createEmptyBorder(0, 4, 4, 4));
		for (javax.swing.JComponent c : new javax.swing.JComponent[]{slayer, gearBox, slayerBottom})
		{
			c.setAlignmentX(Component.LEFT_ALIGNMENT);
			slayerBody.add(c);
		}
		slayerScroll = Osrs.scroll(new JScrollPane(slayerBody));
		slayerScroll.getVerticalScrollBar().setUnitIncrement(16);
		slayerTab.add(slayerScroll, BorderLayout.CENTER);

		tabs.addTab("Goals", null, goalTab);
		JPanel mineTab = new JPanel(new BorderLayout());
		mineTab.setOpaque(false);
		mineTab.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
		mineTab.add(Osrs.scroll(new JScrollPane(minePane)), BorderLayout.CENTER);
		tabs.addTab("My goals", null, mineTab);
		tabs.addTab("Slayer", null, slayerTab);
		tabs.compact();
		// the on-screen box follows the route you're looking at
		tabs.onChange = i -> {
			if (i == 1)
			{
				showMine();
				onGoal.accept(new String[]{"multi", "", Planner.MY_GOALS});
			}
			else if (i == 0 && goals.getSelectedValue() != null)
			{
				Goal g = goals.getSelectedValue();
				onGoal.accept(new String[]{g.kind, g.key, g.label});
			}
		};
		add(tabs, BorderLayout.CENTER);

		Osrs.StoneButton pop = Osrs.button("Open in window");
		pop.setToolTipText("A larger view with item icons, an equipment screen for each gear set, and the Bosses tab");
		pop.addActionListener(e -> actions.openWindow());
		add(pop, BorderLayout.NORTH);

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
		goals.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting())
			{
				showRoute();
				Goal g = goals.getSelectedValue();
				if (g != null)
				{
					onGoal.accept(new String[]{g.kind, g.key, g.label});
				}
			}
		});
		taskList.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && !filling)
			{
				style = null;
				fillStyles();
				showSlayer();
			}
		});
		taskSearch.getDocument().addDocumentListener(new DocumentListener()
		{
			public void insertUpdate(DocumentEvent e)
			{
				fillTasks();
			}

			public void removeUpdate(DocumentEvent e)
			{
				fillTasks();
			}

			public void changedUpdate(DocumentEvent e)
			{
				fillTasks();
			}
		});
		filter();
		fillStyles();
		showSlayer();
	}

	/** Called by the plugin with a fresh snapshot of the account. */
	public void update(Account a, String task, String area, boolean jumpToTask)
	{
		account = a;
		currentTask = task;
		taskArea = area;
		if (jumpToTask)
		{
			taskSearch.setText("");
			taskList.setSelectedValue(AUTO, true);
		}
		taskList.repaint();
		showRoute();
		showMine();
		if (AUTO.equals(taskList.getSelectedValue()))
		{
			fillStyles();
		}
		showSlayer();
	}

	/** The goal list changed: refresh the list, keeping the selection. */
	public void goalsChanged()
	{
		Goal sel = goals.getSelectedValue();
		filter();
		if (sel != null)
		{
			for (int i = 0; i < goalModel.size(); i++)
			{
				if (goalModel.get(i).kind.equals(sel.kind) && goalModel.get(i).key.equals(sel.key))
				{
					goals.setSelectedIndex(i);
					showMine();
					return;
				}
			}
		}
		showRoute();
		showMine();
	}

	/** Called with {kind, key, label} when a goal is picked. */
	public java.util.function.Consumer<String[]> onGoal = g -> { };

	private static final class Goal
	{
		final String kind;
		final String key;
		final String label;

		Goal(String kind, String key, String label)
		{
			this.kind = kind;
			this.key = key;
			this.label = label;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	private void buildGoals()
	{
		data.quests.forEach((k, q) -> {
			if (!q.hidden)
			{
				allGoals.add(new Goal("quest", k, q.name + ("diary".equals(q.kind) ? "" : "miniquest".equals(q.kind) ? " (miniquest)" : " (quest)")));
			}
		});
		data.bosses.keySet().forEach(b -> allGoals.add(new Goal("boss", b, b + " (boss)")));
		Planner.CAPES.forEach((k, n) -> allGoals.add(new Goal("cape", k, n)));
		planner.caTiers().forEach(t -> allGoals.add(new Goal("ca", t, "Combat Achievements: " + t)));
		Planner.SKILLS.forEach(s -> allGoals.add(new Goal("skill", Planner.skillKey(s, 99), "99 " + s + " (skill)")));
		data.items.forEach((k, it) -> {
			if (!it.materialOnly && !it.recipes.isEmpty() || !it.drops.isEmpty() && !it.materialOnly)
			{
				allGoals.add(new Goal("item", k, k + " (item)"));
			}
		});
		java.util.Set<String> listed = new java.util.HashSet<>();
		allGoals.forEach(g -> listed.add(g.kind + ":" + g.key));
		// and items a quest gives or lets you buy (e.g. Barrows gloves)
		planner.rewardItemNames().forEach(n -> {
			if (listed.add("item:" + n))
			{
				allGoals.add(new Goal("item", n, n + " (item)"));
			}
		});
		data.wearQuests.keySet().forEach(n -> {
			if (listed.add("item:" + n))
			{
				allGoals.add(new Goal("item", n, n + " (item)"));
			}
		});
		data.shopRewards.keySet().forEach(n -> {
			if (listed.add("item:" + n))
			{
				allGoals.add(new Goal("item", n, n + " (item)"));
			}
		});
		allGoals.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
	}

	/** Links on the route pages: copy the steps, open a goal, add or remove a goal. */
	private void routeLink(HyperlinkEvent e)
	{
		if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && "copy:".equals(e.getDescription()))
		{
			java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(copyText), null);
			return;
		}
		if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getDescription() != null && e.getDescription().startsWith("pick:"))
		{
			String[] f = e.getDescription().substring(5).split("\\|", 2);
			allGoals.stream().filter(x -> x.kind.equals(f[0]) && x.key.equals(f[1])).findFirst().ifPresent(x -> {
				tabs.select(0);
				search.setText(x.label);
				if (!goalModel.isEmpty())
				{
					goals.setSelectedIndex(0);
				}
			});
			return;
		}
		if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getDescription() != null && e.getDescription().startsWith("goal:"))
		{
			Goal g = goals.getSelectedValue();
			String[] f = e.getDescription().substring(5).split("\\|", 2);
			List<String[]> list = new ArrayList<>(actions.myGoals());
			if (list.stream().anyMatch(m -> m[0].equals(f[0]) && m[1].equals(f[1])))
			{
				list.removeIf(m -> m[0].equals(f[0]) && m[1].equals(f[1]));
			}
			else if (g != null)
			{
				list.add(new String[]{g.kind, g.key, g.label.replaceAll(" \\((quest|diary|boss|item|miniquest)\\)$", "")});
			}
			actions.setMyGoals(list);
		}
	}

	private void filter()
	{
		String q = search.getText().trim().toLowerCase(Locale.ROOT);
		goalModel.clear();
		String typed = Planner.parseSkillGoal(q);
		if (typed != null)
		{
			goalModel.addElement(new Goal("skill", typed, Planner.skillGoalName(typed) + " (skill)"));
		}
		for (Goal g : allGoals)
		{
			if (typed != null && "skill".equals(g.kind) && g.key.equals(typed))
			{
				continue;
			}
			if (goalModel.size() >= MAX_RESULTS)
			{
				break;
			}
			if (q.isEmpty() || g.label.toLowerCase(Locale.ROOT).contains(q))
			{
				goalModel.addElement(g);
			}
		}
	}

	/** Goals that open the most for this account and are within reach, as links that pick them. */
	private String suggestedHtml()
	{
		if (account.levels.isEmpty())
		{
			return "";
		}
		List<String[]> list = new ArrayList<>();
		allGoals.forEach(g -> list.add(new String[]{g.kind, g.key, g.label}));
		List<Planner.Suggestion> top = planner.suggestions(list, account, price, 6);
		if (top.isEmpty())
		{
			return "";
		}
		StringBuilder h = new StringBuilder("<h3>Worth doing next</h3><ul>");
		top.forEach(sg -> {
			Planner.Distance d = sg.distance;
			h.append("<li><a href='pick:").append(d.kind).append('|').append(esc(d.key)).append("'>").append(esc(d.name)).append("</a> <span class=")
				.append(d.ready ? "ok" : "gold").append('>').append(esc(d.text())).append("</span><br><span class=dim>").append(esc(sg.why)).append("</span></li>");
		});
		return h.append("</ul>").toString();
	}

	/** The goals closest to done for this account, as links that pick them. */
	private String closestHtml()
	{
		if (account.levels.isEmpty())
		{
			return "";
		}
		List<String[]> list = new ArrayList<>();
		allGoals.forEach(g -> list.add(new String[]{g.kind, g.key, g.label}));
		List<Planner.Distance> near = planner.closest(list, account, price, 8);
		if (near.isEmpty())
		{
			return "";
		}
		StringBuilder h = new StringBuilder("<h3>Closest goals</h3><ul>");
		near.forEach(d -> h.append("<li><a href='pick:").append(d.kind).append('|').append(esc(d.key)).append("'>").append(esc(d.name)).append("</a> <span class=")
			.append(d.ready ? "ok" : "gold").append('>').append(esc(d.text())).append("</span></li>"));
		return h.append("</ul>").toString();
	}

	private void showRoute()
	{
		route = planPane;
		showRoute(goals.getSelectedValue());
	}

	/** The My goals tab: every goal on the list planned as one route. */
	private void showMine()
	{
		route = minePane;
		try
		{
			showRoute(new Goal("multi", "", Planner.MY_GOALS));
		}
		finally
		{
			route = planPane;
		}
	}

	private void showRoute(Goal g)
	{
		if (g == null)
		{
			route.setText(page("<p>Pick a goal above to see what to do first.</p>" + suggestedHtml() + closestHtml() + accountNote()));
			return;
		}
		Route r;
		StringBuilder h = new StringBuilder();
		if ("multi".equals(g.kind) && actions.myGoals().isEmpty())
		{
			route.setText(page("<h2>" + esc(Planner.MY_GOALS) + "</h2><p>" + esc("Your goal list is empty. On the Goals tab, open any goal and click \"+ Add to my goals\". Goals on the list are planned as one route, with shared quests and levels counted once.") + "</p>"));
			route.setCaretPosition(0);
			return;
		}
		if ("multi".equals(g.kind))
		{
			List<String[]> pairs = new ArrayList<>();
			actions.myGoals().forEach(m -> pairs.add(new String[]{m[0], m[1]}));
			r = planner.planGoals(pairs, account, price);
			h.append("<h2>").append(esc(Planner.MY_GOALS)).append("</h2><p class=dim>Planned as one route: quests and levels they share count once.</p><p>");
			actions.myGoals().forEach(m -> h.append("&bull; <a href='pick:").append(m[0]).append('|').append(m[1]).append("'>").append(esc(m[2]))
				.append("</a> <a href='goal:").append(m[0]).append('|').append(m[1]).append("'><font color='#E07060'>remove</font></a><br>"));
			h.append("</p>");
		}
		else
		{
			r = planner.planGoal(g.kind, g.key, account, price);
			boolean in = actions.myGoals().stream().anyMatch(m -> m[0].equals(g.kind) && m[1].equals(g.key));
			h.append("<h2>").append(esc(r.goal)).append("</h2>");
			if (!"ca".equals(g.kind))
			{
				h.append("<p><a href='goal:").append(g.kind).append('|').append(g.key).append("'>")
					.append(in ? "In my goals &#10003; (remove)" : "+ Add to my goals").append("</a></p>");
			}
		}
		if (account.unclaimed.contains(g.key))
		{
			h.append("<p class=gold>Every task is done: claim the reward from the diary's NPC.</p>");
		}
		if (r.ca != null)
		{
			Route.CaPlan p = r.ca;
			h.append("<p><b>").append(p.have).append(" / ").append(p.need).append("</b> points");
			if (p.left == 0)
			{
				h.append("</p><p class=ok>You have the points. Claim the reward from Ghommal in the Warriors' Guild.</p>");
			}
			else
			{
				h.append(", <b>").append(p.left).append("</b> to go.</p>");
				if (account.caPoints == null)
				{
					h.append("<p class=dim>Progress is read from the game once you log in.</p>");
				}
				h.append("<h3>Tasks to do (").append(p.picks.size()).append(")</h3><p class=dim>Monsters you can fight now first, then easier tiers.</p>");
				String monster = null;
				for (Route.CaPick k : p.picks)
				{
					if (!k.monster.equals(monster))
					{
						monster = k.monster;
						h.append("<p><b class=gold>").append(esc("None".equals(k.monster) ? "Any monster" : k.monster)).append("</b>");
						if (k.access != null)
						{
							h.append(k.ready ? " <span class=ok>ready</span>" : " <span class=bad>locked: " + esc(k.access) + "</span>");
						}
						h.append("</p>");
					}
					h.append("<p>&bull; ").append(esc(k.name)).append(" <span class=dim>(").append(k.tier).append(", ").append(esc(k.type)).append(")</span><br>")
						.append("<span class=dim>").append(esc(k.task)).append("</span></p>");
				}
			}
			route.setText(page(h.toString()));
			route.setCaretPosition(0);
			return;
		}
		if (r.cape != null)
		{
			h.append("<p><b>").append(r.capeDone).append(" / ").append(r.capeTotal).append("</b> ")
				.append(r.cape.startsWith("Quest") ? "quests" : "diaries").append(" done.</p>");
		}
		List<Route.QuestStep> todo = r.todo();
		Route.QpPlan qpPlan = planner.planQuestPoints(r, account, price);
		Route.XpPlan xpPlan = planner.planXpQuests(r, account, price, qpPlan);
		if ("item".equals(g.kind) && !account.ironman && !account.owns(g.key))
		{
			long buy = price.applyAsLong(g.key);
			List<Object[]> parts = buy > 0 ? null : planner.buyParts(g.key, account, price);
			if (buy > 0)
			{
				h.append("<p><b>Quickest:</b> buy it for ~").append(gp(buy)).append(". <span class=dim>The steps are for getting it yourself.</span></p>");
			}
			else if (parts != null)
			{
				long total = 0;
				List<String> names = new ArrayList<>();
				for (Object[] p : parts)
				{
					total += account.owns((String) p[0]) ? 0 : (long) p[2] * (int) p[1];
					names.add(((int) p[1] > 1 ? p[1] + " × " : "") + p[0]);
				}
				h.append("<p><b>Quickest:</b> buy ").append(esc(String.join(" and ", names))).append(" (~").append(gp(total))
					.append(") and make it. <span class=dim>The steps are for getting the parts yourself.</span></p>");
			}
		}
		long membersQuests = todo.stream().filter(q -> data.quests.get(q.key).members).count();
		if (Boolean.FALSE.equals(account.members) && membersQuests > 0)
		{
			h.append("<p class=bad>Needs a members account: ").append(membersQuests).append(" quests on the route are members-only.</p>");
		}
		boolean nothing = todo.isEmpty() && r.skills.stream().allMatch(Route.SkillNeed::met)
			&& (r.qp == null || r.qp.met()) && (r.combat == null || r.combat.met()) && r.others.stream().allMatch(o -> o.met || !o.blocking);
		if (nothing)
		{
			h.append("<p class=ok>You meet every requirement.</p>");
		}
		Route.Journey jy = planner.planJourney(r, account, qpPlan, xpPlan);
		Route.Step first = jy.first();
		if (!nothing && first != null)
		{
			h.append("<div class=next>Next: ").append(stepHtml(first)).append("</div>");
		}
		if ("quest".equals(g.kind) && data.diaryTasks.containsKey(g.key) && !planner.impliedDone(account).contains(g.key))
		{
			List<Planner.DiaryTaskState> ts = planner.diaryTasks(g.key, account);
			long open = ts.stream().filter(t -> t.missing.isEmpty()).count();
			h.append("<h3>Tasks: ").append(open).append(" of ").append(ts.size()).append(" need nothing more</h3>");
			ts.stream().filter(t -> !t.missing.isEmpty()).forEach(t -> h.append("<p>&bull; ").append(esc(t.task))
				.append("<br><span class=bad>needs ").append(esc(String.join(", ", t.missing))).append("</span></p>"));
		}
		if (!jy.trained.isEmpty() || !jy.fromQuests.isEmpty())
		{
			h.append("<h3>Levels</h3><table>");
			for (Route.SkillNeed s : r.skills)
			{
				if (s.have >= s.level)
				{
					continue;
				}
				int t = jy.trained.getOrDefault(s.skill, 0);
				h.append("<tr><td>").append(s.skill).append("</td><td>").append(s.have).append(" &rarr; <b>").append(s.level).append("</b> ")
					.append(t == 0 ? "<span class=ok>(quests cover it)</span>" : "<span class=dim>(train " + t + ")</span>").append("</td></tr>");
			}
			h.append("</table>");
		}
		if (qpPlan != null && !qpPlan.enough())
		{
			h.append("<p class=bad>Only ").append(qpPlan.base + qpPlan.gain).append(" of ").append(qpPlan.need).append(" quest points from quests you can do")
				.append(Boolean.FALSE.equals(account.members) ? "; the rest need membership." : ".").append("</p>");
		}
		if (!jy.steps.isEmpty())
		{
			copyText = jy.toText(r.goal);
			h.append("<h3>Step by step (").append(jy.steps.size()).append(") <a href='copy:'>copy</a></h3>");
			if (jy.trainHours > 0)
			{
				h.append("<p class=dim>About ").append(Ui.hours(jy.trainHours)).append(" of training at efficient rates (Wise Old Man); most players take longer.</p>");
			}
			int n = 1;
			for (Route.Step st : jy.steps)
			{
				boolean train = st.quest == null && st.boss == null && st.item == null;
				h.append("<div class=").append(train ? "trainstep" : "step").append("><span class=num>").append(n++).append(".</span> ")
					.append(stepHtml(st)).append("</div>");
			}

		}
		if (!jy.stuck.isEmpty())
		{
			h.append("<p class=bad>Can't fit in yet: ").append(esc(String.join(", ", jy.stuck))).append("</p>");
		}
		if (!r.steps.isEmpty())
		{
			h.append("<h3>Items on the way</h3><ul>");
			for (Route.ItemStep s : r.steps)
			{
				h.append("<li>").append(s.how.substring(0, 1).toUpperCase(Locale.ROOT)).append(s.how.substring(1)).append(' ')
					.append(s.qty > 1 ? s.qty + " &times; " : "").append(esc(s.item)).append(s.from != null ? ("claim".equals(s.how) || "reward".equals(s.how) ? " after " : " from ") + esc(s.from) : "")
					.append(s.note != null ? "<br><span class=dim>" + esc(s.note) + "</span>" : "");
				long p = price.applyAsLong(s.item);
				if ("buy".equals(s.how) && p > 0)
				{
					h.append(" <span class=dim>~").append(gp(p * s.qty)).append("</span>");
				}
				h.append(account.owns(s.item) ? " <span class=ok>(have)</span>" : "").append("</li>");
			}
			h.append("</ul>");
		}
		List<String> also = new ArrayList<>();
		r.others.stream().filter(o -> !o.met).forEach(o -> also.add(esc(o.text) + (o.blocking ? "" : " <span class=dim>(optional)</span>")));
		r.choices.forEach(c -> also.add("<span class=dim>Chose the closest of: " + esc(c) + "</span>"));
		if (!also.isEmpty())
		{
			h.append("<h3>Also needed</h3><ul>");
			also.forEach(x -> h.append("<li>").append(x).append("</li>"));
			h.append("</ul>");
		}
		h.append(accountNote());
		route.setText(page(h.toString()));
		route.setCaretPosition(0);
	}

	private String stepHtml(Route.Step st)
	{
		if (st.quest != null)
		{
			String why = "qp".equals(st.reason) ? " <span class=dim>(+" + st.qpGain + " QP)</span>"
				: "xp".equals(st.reason) ? " <span class=dim>(saves training)</span>" : "";
			return ("start".equals(st.kind) ? "Start " : "") + "<a href='" + wiki(st.quest.name) + "'>" + esc(st.quest.name) + "</a>" + why
				+ (st.completes != null && actions.myGoals().size() > 1 ? " <span class=gold>&#9733; goal</span>" : "")
				+ (st.levels.isEmpty() ? "" : " <span class=ok>" + esc(st.levelText()) + "</span>")
				+ st.lamps.entrySet().stream().map(e -> " <span class=gold>lamp: " + java.text.NumberFormat.getIntegerInstance(Locale.ENGLISH).format(Math.round(e.getValue())) + " " + e.getKey() + "</span>")
				.collect(java.util.stream.Collectors.joining())
				+ (st.lampsKept > 0 ? " <span class=dim>(keep " + st.lampsKept + " lamp" + (st.lampsKept == 1 ? "" : "s") + ")</span>" : "")
				+ st.boosts.stream().map(b -> " <span class=gold>" + esc(b.text()) + "</span>").collect(java.util.stream.Collectors.joining());
		}
		if ("kill".equals(st.kind) || "item".equals(st.kind))
		{
			return esc(st.text()) + (st.item != null && st.forWhat != null && !st.forWhat.equals(st.item.item) ? " <span class=dim>for " + esc(st.forWhat) + "</span>" : "")
				+ (st.completes != null && actions.myGoals().size() > 1 ? " <span class=gold>&#9733; goal</span>" : "");
		}
		return "<b class=gold>" + esc(st.text()) + "</b>" + (st.boostable ? " <span class=dim>(a boost is fine)</span>" : "");
	}

	private String selectedTask()
	{
		String sel = taskList.getSelectedValue();
		return sel == null || AUTO.equals(sel) ? currentTask : sel;
	}

	/** The task list, filtered by the search box; "Current task" always stays first. */
	private void fillTasks()
	{
		filling = true;
		String keep = taskList.getSelectedValue();
		String q = taskSearch.getText().trim().toLowerCase(Locale.ROOT);
		taskModel.clear();
		taskModel.addElement(AUTO);
		new TreeMap<>(data.tasks).keySet().stream().filter(t -> q.isEmpty() || t.toLowerCase(Locale.ROOT).contains(q)).forEach(taskModel::addElement);
		if (keep != null && taskModel.contains(keep))
		{
			taskList.setSelectedValue(keep, true);
		}
		else if (!q.isEmpty() && taskModel.size() > 1)
		{
			filling = false;
			taskList.setSelectedIndex(1);
			return;
		}
		filling = false;
	}

	/** One stone button per gear style the Wiki suggests for the task. */
	private void fillStyles()
	{
		styleRow.removeAll();
		GameData.SlayerTask t = advisor.find(selectedTask());
		if (t != null && t.styles.size() > 1)
		{
			javax.swing.ButtonGroup g = new javax.swing.ButtonGroup();
			for (GameData.GearStyle sg : t.styles)
			{
				Osrs.StoneButton b = Osrs.toggle(sg.style.replaceAll(" \\(.*\\)$", ""), null, sg.style.equals(style));
				b.setFont(Ui.small());
				b.setToolTipText(sg.style);
				b.addActionListener(e -> {
					style = sg.style;
					showSlayer();
				});
				g.add(b);
				styleRow.add(b);
			}
		}
		styleRow.revalidate();
		styleRow.repaint();
	}

	/** Lists drawn like the window's: dark cards, the game's font, gold when picked. */
	private void listLook(JList<?> list)
	{
		list.setBackground(Ui.CARD);
		list.setCellRenderer(new javax.swing.DefaultListCellRenderer()
		{
			@Override
			public java.awt.Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus)
			{
				javax.swing.JLabel c = (javax.swing.JLabel) super.getListCellRendererComponent(l, value, index, sel, focus);
				String text = String.valueOf(value);
				if (AUTO.equals(text))
				{
					text = "<html><b>Current task</b>" + (currentTask != null ? " <font color='#958B7A'>" + esc(currentTask) + "</font>" : "") + "</html>";
				}
				else if (value instanceof Goal)
				{
					Goal g = (Goal) value;
					java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.*) \\((quest|miniquest|boss|item)\\)$").matcher(g.label);
					text = m.matches() ? "<html>" + esc(m.group(1)) + " <font color='#958B7A'>" + m.group(2) + "</font></html>" : g.label;
				}
				c.setText(text);
				c.setFont(Ui.small());
				c.setBorder(BorderFactory.createEmptyBorder(2, 5, 2, 5));
				c.setBackground(sel ? Ui.CARD_HI : Ui.CARD);
				c.setForeground(sel ? Ui.GOLD : Ui.TEXT);
				return c;
			}
		});
	}

	private void showSlayer()
	{
		String name = selectedTask();
		if (name == null)
		{
			hideGear();
			slayer.setText(page("<p>No Slayer task right now. Get one from a Slayer master, or pick any task above to look it up.</p>"));
			mapPlaces(null, new ArrayList<>());
			return;
		}
		GameData.SlayerTask t = advisor.find(name);
		if (t == null)
		{
			GameData.Boss b = data.bosses.values().stream().filter(x -> x.name.equalsIgnoreCase(name)).findFirst().orElse(null);
			hideGear();
			slayer.setText(page("<h2>" + esc(name) + "</h2><p>" + (b != null ? "A boss task: pick it on the Goals tab for its requirements. "
				: "This task is not in the bundled data yet. ") + "<a href='" + wiki(b != null ? b.name : name) + "'>Wiki page</a></p>"));
			mapPlaces(null, new ArrayList<>());
			return;
		}
		SlayerAdvisor.Advice ad = advisor.advise(t, account, style, config.gearBudget() * 1000L, price);
		StringBuilder h = new StringBuilder();
		h.append("<h2>").append(esc(t.name)).append("</h2>");
		boolean current = name.equals(currentTask) && AUTO.equals(taskList.getSelectedValue());
		if (current)
		{
			h.append("<p class=dim>Your current task").append(taskArea != null ? ", assigned in <b>" + esc(taskArea) + "</b>" : "").append("</p>");
		}
		boolean allMet = ad.requirements.stream().allMatch(l -> l.met);
		if (!allMet)
		{
			h.append("<h3>To be assigned this task</h3><ul>");
			ad.requirements.forEach(l -> h.append("<li class=").append(l.met ? "ok" : "bad").append('>').append(esc(l.text)).append("</li>"));
			h.append("</ul>");
		}

		if (ad.monster != null)
		{
			GameData.Monster m = ad.monster;
			h.append("<h3>").append(esc(m.name)).append(m.combat != null ? " (level " + m.combat + ")" : "").append("</h3><p>");
			if (ad.weakestStyle != null)
			{
				h.append("Weakest against: <b>").append(ad.weakestStyle).append("</b><br>");
			}
			if (ad.weakness != null)
			{
				h.append("Elemental weakness: <b>").append(esc(ad.weakness)).append("</b><br>");
				if (ad.weaknessSpell != null)
				{
					h.append("Spell: ").append(esc(ad.weaknessSpell)).append("<br>");
				}
			}
			if (!m.attributes.isEmpty())
			{
				h.append("Type: ").append(esc(String.join(", ", m.attributes))).append("<br>");
			}
			if (!m.attackStyle.isEmpty())
			{
				h.append("Attacks with: ").append(esc(String.join(", ", m.attackStyle))).append("<br>");
			}
			h.append("<a href='").append(wiki(m.page != null ? m.page : m.name)).append("'>Monster page</a></p>");
		}

		h.append("<h3>Where</h3>");
		if (!ad.places.isEmpty() && config.showOnWorldMap())
		{
			h.append("<p class=dim>Marked on your world map. \"Show path\" uses the Shortest Path plugin if you have it.</p>");
		}
		if (ad.places.isEmpty())
		{
			h.append("<p class=dim>No locations in the data. <a href='").append(wiki(t.page)).append("'>Task page</a></p>");
		}
		else
		{
			h.append("<ul>");
			for (SlayerAdvisor.Place p : ad.places)
			{
				GameData.Location l = p.loc;
				String cls = p.access == SlayerAdvisor.Access.OPEN ? "ok" : p.access == SlayerAdvisor.Access.LOCKED ? "bad" : "dim";
				boolean assigned = current && taskArea != null && sameArea(l.name, taskArea);
				h.append("<li class=").append(cls).append('>').append(assigned ? "<b>&#9733; " : "").append(esc(l.name)).append(assigned ? "</b>" : "");
				List<String> tags = new ArrayList<>();
				if (l.amount != null)
				{
					tags.add(l.amount + " spawns");
				}
				if (l.multi)
				{
					tags.add("multi");
				}
				if (l.cannon)
				{
					tags.add("cannon");
				}
				if (l.safespot)
				{
					tags.add("safespot");
				}
				if (l.inWilderness())
				{
					tags.add(l.wilderness.isNumber() ? "Wilderness " + l.wilderness.getAsInt() : "Wilderness");
				}
				if (l.taskOnly)
				{
					tags.add("task only");
				}
				if (!tags.isEmpty())
				{
					h.append(" <span class=dim>(").append(String.join(", ", tags)).append(")</span>");
				}
				if (l.accessApprox && p.access != SlayerAdvisor.Access.UNKNOWN)
				{
					h.append("<br><span class=dim>Access judged from the nearest mapped spot</span>");
				}
				if (p.access == SlayerAdvisor.Access.LOCKED)
				{
					h.append("<br><span class=bad>Needs ").append(esc(String.join(", ", p.missing))).append("</span>");
				}
				else if (p.access == SlayerAdvisor.Access.UNKNOWN)
				{
					h.append("<br><span class=dim>Access not known</span>");
				}
				int[] pin = centre(l);
				if (pin != null)
				{
					h.append("<br><a href='path:").append(pin[0]).append(',').append(pin[1]).append(',').append(l.plane).append("'>Show path</a>");
				}
				h.append("</li>");
			}
			h.append("</ul>");
		}

		int gearAt = -1;
		if (ad.gear != null)
		{
			gearAt = h.length();
			showGear(ad);
			h.append("<p class=dim>DPS on task with your levels");
			ad.builds.stream().filter(b -> b.dps != null && !b.dps.effects.isEmpty()).findFirst()
				.ifPresent(b -> h.append(", with ").append(esc(String.join(", ", b.dps.effects))));
			h.append(". Special attacks and bolt effects aren't counted. Gear you lack the levels or quests for is left out of Yours and Budget.");
			if (!ad.upgrades.isEmpty())
			{
				h.append("</p><h3>Upgrades for this task</h3><table>");
				long budget = config.gearBudget() * 1000L;
				ad.upgrades.stream().sorted(java.util.Comparator.comparing((SlayerAdvisor.Upgrade u) -> !(u.owned || u.price < 0 || u.price <= budget)))
					.limit(6).forEach(u -> h.append("<tr><td>").append(esc(u.item)).append("<br><span class=dim>").append(esc(u.slot))
					.append(u.owned ? ", you own it" : u.price >= 0 ? ", ~" + gp(u.price) : u.source != null ? ", " + esc(u.source) : ", from " + esc(u.fromQuest)).append("</span>")
					.append(u.needs.isEmpty() ? "" : "<br><span class=bad>needs " + esc(String.join(", ", u.needs)) + "</span>")
					.append(String.format(Locale.ENGLISH, "</td><td class=ok>+%.2f</td></tr>", u.gain)));
				h.append("</table><p class=dim>");
			}
			ad.builds.stream().filter(b -> b.known < b.items).findFirst()
				.ifPresent(b -> h.append(" Some items have no bonuses table and count as zero."));
			h.append("</p>");
			h.append("<p class=dim>Budget ").append(gp(config.gearBudget() * 1000L)).append(", upgrades cost ").append(gp(ad.budgetSpent))
				.append(". Rankings from the Wiki's recommended equipment.</p>");
		}
		else
		{
			h.append("<p class=dim>The Wiki has no recommended gear table for this task.</p>");
		}
		h.append("<p><a href='").append(wiki(t.page)).append("'>Task page</a></p>");
		if (gearAt < 0)
		{
			gearAt = h.length();
			gearBox.setVisible(false);
		}
		slayer.setText(page(h.substring(0, gearAt)));
		slayerBottom.setText(page(h.substring(gearAt)));
		slayerBottom.setVisible(gearAt < h.length());
		slayer.setCaretPosition(0);
		slayerBottom.setCaretPosition(0);
		slayerScroll.getVerticalScrollBar().setValue(0);
		mapPlaces(t.name, ad.places);
	}

	private void hideGear()
	{
		gearBox.setVisible(false);
		slayerBottom.setVisible(false);
	}

	/** The gear block: the style, Yours / Budget / Best, the equipment grid and the three sets' DPS. */
	private void showGear(SlayerAdvisor.Advice ad)
	{
		gearBox.removeAll();
		gearBox.setVisible(true);
		JLabel head = Ui.label("Gear: " + ad.gear.style, Ui.heading(), Ui.GOLD);
		head.setAlignmentX(Component.CENTER_ALIGNMENT);
		gearBox.add(head);
		gearBox.add(Ui.gap(4));
		if (!account.bankSeen)
		{
			JLabel bank = Ui.label("<html><center>Open your bank once so your own gear is included.</center></html>", Ui.small(), Ui.DIM);
			bank.setAlignmentX(Component.CENTER_ALIGNMENT);
			gearBox.add(bank);
			gearBox.add(Ui.gap(4));
		}
		JPanel tiers = new JPanel(new GridLayout(1, 3, 3, 0));
		tiers.setOpaque(false);
		javax.swing.ButtonGroup bg = new javax.swing.ButtonGroup();
		for (int i = 0; i < 3; i++)
		{
			int ti = i;
			javax.swing.JToggleButton b = Osrs.toggle(EquipmentGrid.TIERS[i], null, gearTier == i);
			b.setFont(Ui.small());
			b.addActionListener(e -> {
				gearTier = ti;
				showGear(ad);
			});
			bg.add(b);
			tiers.add(b);
		}
		tiers.setMaximumSize(new Dimension(190, 24));
		tiers.setAlignmentX(Component.CENTER_ALIGNMENT);
		gearBox.add(tiers);
		gearBox.add(Ui.gap(6));
		JPanel grid = EquipmentGrid.grid(ad, gearTier, this::itemIcon, price, 38);
		grid.setMaximumSize(grid.getPreferredSize());
		grid.setAlignmentX(Component.CENTER_ALIGNMENT);
		gearBox.add(grid);
		JLabel hint = Ui.label("Hover a slot for the item, click for its Wiki page", Ui.small(), Ui.DIM);
		hint.setAlignmentX(Component.CENTER_ALIGNMENT);
		gearBox.add(Ui.gap(3));
		gearBox.add(hint);
		gearBox.add(Ui.gap(8));
		// the three sets side by side; the shown one is outlined, and a click shows it
		JPanel sets = new JPanel(new GridLayout(1, 3, 3, 0));
		sets.setOpaque(false);
		for (int i = 0; i < ad.builds.size() && i < 3; i++)
		{
			SlayerAdvisor.Build b = ad.builds.get(i);
			int ti = i;
			JPanel c = new JPanel();
			c.setLayout(new javax.swing.BoxLayout(c, javax.swing.BoxLayout.Y_AXIS));
			c.setBackground(Ui.CARD);
			c.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(i == gearTier ? Ui.GOLD : Ui.EDGE),
				BorderFactory.createEmptyBorder(3, 4, 3, 4)));
			c.add(Ui.label(EquipmentGrid.TIERS[i], Ui.small(), i == gearTier ? Ui.GOLD : Ui.TEXT));
			c.add(Ui.label(b.dps != null ? String.format(Locale.ENGLISH, "%.2f", b.dps.dps) : "–", Ui.heading(), Ui.TEXT));
			c.add(Ui.label(b.dps != null ? "DPS · max " + b.dps.maxHit : "DPS", Ui.small(), Ui.DIM));
			if (b.dps != null)
			{
				c.setToolTipText(String.format(Locale.ENGLISH, "<html><b>%s</b><br>%.2f DPS, max hit %d, %d%% accuracy<br>+%d %s, %s</html>",
					EquipmentGrid.TIERS[i], b.dps.dps, b.dps.maxHit, Math.round(b.dps.accuracy * 100), b.attack, b.attackType.toLowerCase(Locale.ROOT),
					"Magic".equals(b.attackType) ? String.format(Locale.ENGLISH, "+%.0f%% magic damage", b.magicDamage) : "+" + b.strength + " strength"));
			}
			Ui.onClick(c, () -> {
				gearTier = ti;
				showGear(ad);
			});
			sets.add(c);
		}
		sets.setMaximumSize(new Dimension(Integer.MAX_VALUE, sets.getPreferredSize().height));
		sets.setAlignmentX(Component.CENTER_ALIGNMENT);
		gearBox.add(sets);
		if (gearTier == 1 && ad.budgetSpent > 0)
		{
			JLabel spent = Ui.label("Upgrades cost " + gp(ad.budgetSpent) + " of " + gp(config.gearBudget() * 1000L), Ui.small(), Ui.DIM);
			spent.setAlignmentX(Component.CENTER_ALIGNMENT);
			gearBox.add(Ui.gap(3));
			gearBox.add(spent);
		}
		gearBox.revalidate();
		gearBox.repaint();
	}

	private javax.swing.ImageIcon itemIcon(String item, Runnable repaint)
	{
		javax.swing.ImageIcon cached = iconCache.get(item);
		if (cached != null)
		{
			return cached;
		}
		java.awt.image.BufferedImage img = actions.itemImage(item, repaint);
		if (img == null)
		{
			return null;
		}
		javax.swing.ImageIcon icon = new javax.swing.ImageIcon(img);
		iconCache.put(item, icon);
		return icon;
	}

	/** A panel that fits the scroll pane's width, so the text wraps to the sidebar. */
	private static final class TrackWidth extends JPanel implements javax.swing.Scrollable
	{
		@Override
		public Dimension getPreferredScrollableViewportSize()
		{
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d)
		{
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d)
		{
			return r.height;
		}

		@Override
		public boolean getScrollableTracksViewportWidth()
		{
			return true;
		}

		@Override
		public boolean getScrollableTracksViewportHeight()
		{
			return false;
		}
	}

	private void mapPlaces(String task, List<SlayerAdvisor.Place> places)
	{
		StringBuilder key = new StringBuilder(String.valueOf(task)).append(config.showOnWorldMap());
		places.forEach(p -> key.append(p.access.ordinal()));
		if (!key.toString().equals(shownKey))
		{
			shownKey = key.toString();
			actions.showOnMap(task, config.showOnWorldMap() ? places : new ArrayList<>());
		}
	}

	/** The map pin nearest the middle of a location's pins. */
	public static int[] centre(GameData.Location l)
	{
		if (l.pins.isEmpty())
		{
			return null;
		}
		double cx = l.pins.stream().mapToInt(p -> p[0]).average().orElse(0);
		double cy = l.pins.stream().mapToInt(p -> p[1]).average().orElse(0);
		return l.pins.stream().min(java.util.Comparator.comparingDouble(p -> Math.hypot(p[0] - cx, p[1] - cy))).orElse(null);
	}

	/** Does a Wiki location name match the area a Slayer master (Konar) named? */
	static boolean sameArea(String place, String area)
	{
		String p = place.toLowerCase(Locale.ROOT).replace("the ", "");
		String a = area.toLowerCase(Locale.ROOT).replace("the ", "");
		return p.contains(a) || a.contains(p);
	}

	private String accountNote()
	{
		return account.levels.isEmpty() ? "<p class=dim>Log in to check the route against your account.</p>" : "";
	}

	private static JEditorPane html()
	{
		JEditorPane p = new JEditorPane();
		p.setEditable(false);
		HTMLEditorKit kit = new HTMLEditorKit();
		StyleSheet css = kit.getStyleSheet();
		// the text takes the pane's font (the game's small font); colours are the window's
		css.addRule("body { color: #D8D2C4; background: #2B2620; margin: 6px; }");
		css.addRule("h2 { color: #FF981F; margin: 2px 0 4px 0; font-weight: bold; }");
		css.addRule("h3 { color: #E8C66A; margin: 10px 0 3px 0; font-weight: bold; }");
		css.addRule("p, li, div { color: #D8D2C4; } p { margin: 3px 0; }");
		css.addRule("a { color: #7FB8FF; }");
		css.addRule(".ok { color: #6FCF6F; } .bad { color: #E07060; } .dim { color: #958B7A; } .gold { color: #FF981F; }");
		css.addRule(".next { color: #FFFFFF; background: #3A3228; padding: 5px; border-left: 3px solid #FF981F; margin: 6px 0; }");
		css.addRule("td, th { color: #D8D2C4; padding: 1px 3px; vertical-align: top; } th { color: #E8C66A; text-align: left; }");
		css.addRule(".step { background: #332C24; padding: 3px 4px; margin: 0 0 2px 0; border-left: 2px solid #4A3F30; }");
		css.addRule(".trainstep { background: #3A3228; padding: 3px 4px; margin: 0 0 2px 0; border-left: 2px solid #FF981F; }");
		css.addRule(".num { color: #958B7A; }");
		css.addRule("ul, ol { margin-left: 14px; margin-top: 2px; }");
		css.addRule(".slot { margin: 3px 0; }");
		p.setEditorKit(kit);
		p.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
		p.setFont(Ui.small());
		p.setBackground(Ui.CARD);
		p.setForeground(Ui.TEXT);
		p.addHyperlinkListener(e -> {
			if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getURL() != null && e.getURL().getProtocol().startsWith("http"))
			{
				LinkBrowser.browse(e.getURL().toString());
			}
		});
		return p;
	}

	private static String page(String body)
	{
		return "<html><body>" + body + "</body></html>";
	}

	private static String wiki(String page)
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

	private static String gp(long v)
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

	private static String esc(String s)
	{
		return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}
}
