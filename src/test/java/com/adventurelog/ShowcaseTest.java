package com.adventurelog;

import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.Planner;
import com.adventurelog.plan.Route;
import com.adventurelog.slayer.SlayerAdvisor;
import com.adventurelog.ui.AdventureLogPanel;
import com.adventurelog.ui.AdventureLogView;
import com.adventurelog.ui.NextStepOverlay;
import com.adventurelog.ui.PanelActions;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.overlay.components.PanelComponent;
import org.junit.Test;
import static org.junit.Assert.assertNotNull;

/**
 * Sample pictures of the plugin for showing people, with a made-up mid-game account: the window's route
 * planner and Slayer tab, the sidebar, and the on-screen next-step box. Drawn outside the game, so the
 * box sits on a plain background; saved to build/showcase/.
 */
public class ShowcaseTest
{
	static Account sample(GameData data, Planner planner)
	{
		Account a = new Account();
		int[] lv = {70, 72, 65, 68, 52, 66, 40, 45, 72, 55, 48, 58, 60, 62, 61, 45, 64, 60, 65, 68, 60, 70, 50, 1};
		for (int i = 0; i < Planner.SKILLS.size(); i++)
		{
			String s = Planner.SKILLS.get(i);
			a.levels.put(s, lv[i]);
			// part-way into each level, so the bars show progress
			a.xp.put(s, (int) (Planner.xpForLevel(lv[i]) + 0.55 * (Planner.xpForLevel(lv[i] + 1) - Planner.xpForLevel(lv[i]))));
		}
		for (String q : new String[]{"MONKEY_MADNESS_I", "HEROES_QUEST", "THE_FREMENNIK_TRIALS", "LOST_CITY", "HORROR_FROM_THE_DEEP",
			"ANIMAL_MAGNETISM", "THE_DIG_SITE", "REGICIDE", "BONE_VOYAGE", "DRAGON_SLAYER_I", "WATERFALL_QUEST", "PRIEST_IN_PERIL"})
		{
			a.done.add(q);
		}
		// a mid-game player has done most of the easier quests their levels allow
		for (int pass = 0; pass < 6; pass++)
		{
			for (java.util.Map.Entry<String, GameData.Quest> e : data.quests.entrySet())
			{
				GameData.Quest q = e.getValue();
				if (!q.hidden && "quest".equals(q.kind) && ("Novice".equals(q.difficulty) || "Intermediate".equals(q.difficulty))
					&& !e.getKey().startsWith("DRAGON_SLAYER_II") && q.requires.stream().allMatch(r -> !"qp".equals(r.type) && planner.has(r, a, planner.impliedDone(a))))
				{
					a.done.add(e.getKey());
				}
			}
		}
		a.members = true;
		a.kudos = 153;
		for (String it : new String[]{"Abyssal whip", "Dragon defender", "Barrows gloves", "Amulet of fury", "Helm of neitiznot",
			"Fighter torso", "Dragon boots", "Rune platelegs", "Berserker ring", "Magic shortbow", "Black d'hide body"})
		{
			a.owned.put(it, 1);
		}
		a.bankSeen = true;
		a.slayerPoints = 420;
		a.slayerStreak = 36;
		a.slayerRewardsKnown = true;
		a.slayerUnlocks.add("Gargoyle Smasher");
		a.slayerUnlocks.add("Seeing Red");
		return a;
	}

	@Test
	public void showcase() throws Exception
	{
		System.setProperty("java.awt.headless", "true");
		PlannerTest.load();
		GameData data = PlannerTest.data;
		Planner planner = new Planner(data);
		AdventureLogConfig config = new AdventureLogConfig()
		{
		};
		Account a = sample(data, planner);
		a.started.add("LEGENDS_QUEST");
		File dir = new File("build/showcase");
		dir.mkdirs();
		WindowPreviewTest icons = new WindowPreviewTest();
		PanelActions actions = new PanelActions()
		{
			public void showOnMap(String task, List<SlayerAdvisor.Place> places)
			{
			}

			public void pathTo(int x, int y, int plane)
			{
			}


			public BufferedImage itemImage(String item, Runnable onLoaded)
			{
				return icons.wikiIcon(item);
			}

			public BufferedImage skillIcon(String skill)
			{
				return icons.wikiIcon(skill.substring(0, 1).toUpperCase(Locale.ROOT) + skill.substring(1).toLowerCase(Locale.ROOT) + "_icon");
			}

			public void openWindow()
			{
			}
		};

		// the window
		AdventureLogView[] v = new AdventureLogView[1];
		SwingUtilities.invokeAndWait(() -> {
			v[0] = new AdventureLogView(data, planner, new SlayerAdvisor(data, planner), config, PlannerTest.price, actions);
			v[0].forceRedraw = true;
			v[0].update(a, "Abyssal demons", "Catacombs of Kourend");
			v[0].selectGoal("Dragon Slayer II");
		});
		WindowPreviewTest.save(v[0], new File(dir, "1-route-planner.png"));
		WindowPreviewTest.saveTall(v[0], new File(dir, "tall.png"));
		BufferedImage tall = ImageIO.read(new File(dir, "tall.png"));
		ImageIO.write(tall.getSubimage(0, 0, tall.getWidth(), Math.min(tall.getHeight(), 1500)), "png", new File(dir, "2-step-by-step.png"));
		new File(dir, "tall.png").delete();
		SwingUtilities.invokeAndWait(() -> v[0].showTab(AdventureLogView.TAB_SLAYER));
		SwingUtilities.invokeAndWait(() -> WindowPreviewTest.click(v[0], "Melee"));
		SwingUtilities.invokeAndWait(() -> WindowPreviewTest.click(v[0], "Yours"));
		WindowPreviewTest.save(v[0], new File(dir, "3-slayer-your-gear.png"));
		WindowPreviewTest.saveTall(v[0], new File(dir, "tall.png"), "Upgrades for this task");
		BufferedImage slay = ImageIO.read(new File(dir, "tall.png"));
		ImageIO.write(slay, "png", new File(dir, "9-gear-upgrades-full.png"));
		new File(dir, "tall.png").delete();
		// the budget plan: press the button and wait for it to finish
		SwingUtilities.invokeAndWait(() -> WindowPreviewTest.click(v[0], "Plan what to buy"));
		for (int i = 0; i < 600 && WindowPreviewTest.has(v[0], "Working it out…"); i++)
		{
			Thread.sleep(100);
		}
		Thread.sleep(300);
		SwingUtilities.invokeAndWait(() -> { });
		WindowPreviewTest.saveTall(v[0], new File(dir, "tall.png"), "Upgrades for this task");
		BufferedImage spend = ImageIO.read(new File(dir, "tall.png"));
		ImageIO.write(spend.getSubimage(0, Math.max(0, spend.getHeight() - 700), spend.getWidth(), Math.min(700, spend.getHeight())), "png", new File(dir, "17-budget-plan.png"));
		new File(dir, "tall.png").delete();
		SwingUtilities.invokeAndWait(() -> WindowPreviewTest.click(v[0], "Best"));
		WindowPreviewTest.save(v[0], new File(dir, "4-slayer-best-in-slot.png"));
		SwingUtilities.invokeAndWait(() -> {
			actions.setMyGoals(java.util.Arrays.asList(new String[]{"quest", "DRAGON_SLAYER_II", "Dragon Slayer II"},
				new String[]{"item", "Ferocious gloves", "Ferocious gloves"}, new String[]{"quest", "SONG_OF_THE_ELVES", "Song of the Elves"}));
			v[0].goalsChanged();
			v[0].selectGoal("My goals");
		});
		WindowPreviewTest.save(v[0], new File(dir, "8-my-goals-tab.png"));
		WindowPreviewTest.saveTall(v[0], new File(dir, "tall.png"), Planner.MY_GOALS);
		tall = ImageIO.read(new File(dir, "tall.png"));
		ImageIO.write(tall.getSubimage(0, 0, tall.getWidth(), Math.min(tall.getHeight(), 1500)), "png", new File(dir, "8-my-goals.png"));
		new File(dir, "tall.png").delete();
		SwingUtilities.invokeAndWait(() -> actions.setMyGoals(new java.util.ArrayList<>()));
		SwingUtilities.invokeAndWait(() -> {
			v[0].selectGoal("");
			WindowPreviewTest.click(v[0], "Closest");
		});
		WindowPreviewTest.save(v[0], new File(dir, "10-closest-goals.png"));
		// a mid-game account's Combat Achievements: every Easy task and the Medium kill-count ones
		for (GameData.CaTask c : data.caTasks)
		{
			if ("Easy".equals(c.tier) || "Medium".equals(c.tier) && "Kill Count".equals(c.type))
			{
				a.caDone.add(c.id);
			}
		}
		a.caPoints = null;
		SwingUtilities.invokeAndWait(() -> {
			v[0].update(a, "Abyssal demons", "Catacombs of Kourend");
			WindowPreviewTest.click(v[0], "All");
			v[0].selectGoal("Combat Achievements: Hard");
		});
		WindowPreviewTest.save(v[0], new File(dir, "11-combat-achievements.png"));
		SwingUtilities.invokeAndWait(() -> v[0].selectGoal("Quest point cape"));
		WindowPreviewTest.save(v[0], new File(dir, "12-quest-cape.png"));
		SwingUtilities.invokeAndWait(() -> v[0].selectBoss("Vorkath"));
		WindowPreviewTest.save(v[0], new File(dir, "13-boss-tab.png"));
		SwingUtilities.invokeAndWait(() -> v[0].selectPoints());
		WindowPreviewTest.save(v[0], new File(dir, "18-slayer-points.png"));
		// a sample week of play for the progress log
		long now = System.currentTimeMillis(), day = 24L * 60 * 60 * 1000;
		PanelActions.HISTORY.clear();
		Object[][] sampleLog = {
			{6, "quest", "THE_GRAND_TREE", "The Grand Tree", 0}, {6, "level", "Agility", "Agility 61", 61},
			{5, "level", "Herblore", "Herblore 57 → 59", 59}, {4, "quest", "TROLL_STRONGHOLD", "Troll Stronghold", 0},
			{4, "level", "Hitpoints", "Hitpoints 78", 78}, {3, "diary", "ARDOUGNE_MEDIUM", "Ardougne Medium Diary", 0},
			{2, "level", "Slayer", "Slayer 79", 79}, {1, "quest", "EADGARS_RUSE", "Eadgar's Ruse", 0},
			{1, "level", "Herblore", "Herblore 60", 60}, {0, "miniquest", "BARBARIAN_TRAINING", "Barbarian Training", 0},
			{0, "level", "Strength", "Strength 85", 85}};
		for (Object[] e : sampleLog)
		{
			PanelActions.HISTORY.add(new com.adventurelog.plan.History.Entry(now - (int) e[0] * day, (String) e[1], (String) e[2], (String) e[3], (int) e[4]));
		}
		PanelActions.PROGRESS.clear();
		SwingUtilities.invokeAndWait(() -> {
			actions.setMyGoals(java.util.Arrays.asList(new String[]{"quest", "DRAGON_SLAYER_II", "Dragon Slayer II"},
				new String[]{"item", "Ferocious gloves", "Ferocious gloves"}));
			v[0].goalsChanged();
			for (String[] g : actions.myGoals())
			{
				com.adventurelog.plan.Route gr = planner.planGoal(g[0], g[1], a, PlannerTest.price);
				com.adventurelog.plan.History.record(PanelActions.PROGRESS, gr.goal, Math.max(0, gr.percent(a) - 12), now - 8 * day);
			}
			v[0].selectGoal("Progress log");
		});
		WindowPreviewTest.save(v[0], new File(dir, "19-progress-log.png"));
		SwingUtilities.invokeAndWait(() -> {
			actions.setMyGoals(new java.util.ArrayList<>());
			v[0].goalsChanged();
		});
		PanelActions.HISTORY.clear();
		PanelActions.PROGRESS.clear();
		SwingUtilities.invokeAndWait(() -> v[0].selectGoal("Abyssal tentacle"));
		WindowPreviewTest.save(v[0], new File(dir, "21-buy-the-parts.png"));
		SwingUtilities.invokeAndWait(() -> v[0].selectCategory("suggested", "Suggested"));
		WindowPreviewTest.save(v[0], new File(dir, "20-suggested.png"));
		SwingUtilities.invokeAndWait(() -> v[0].selectCategory("all", "All"));
		SwingUtilities.invokeAndWait(() -> v[0].selectBlocks());
		WindowPreviewTest.save(v[0], new File(dir, "14-block-and-skip.png"));
		SwingUtilities.invokeAndWait(() -> v[0].selectGoal("80 Agility"));
		WindowPreviewTest.save(v[0], new File(dir, "16-skill-goal.png"));
		SwingUtilities.invokeAndWait(() -> v[0].selectGoal("Ardougne Hard Diary"));
		WindowPreviewTest.saveTall(v[0], new File(dir, "tall.png"));
		BufferedImage diary = ImageIO.read(new File(dir, "tall.png"));
		ImageIO.write(diary.getSubimage(0, 0, diary.getWidth(), Math.min(diary.getHeight(), 1400)), "png", new File(dir, "15-diary-tasks.png"));
		new File(dir, "tall.png").delete();
		SwingUtilities.invokeAndWait(() -> WindowPreviewTest.click(v[0], "All"));

		// the sidebar
		AdventureLogPanel[] p = new AdventureLogPanel[1];
		SwingUtilities.invokeAndWait(() -> {
			p[0] = new AdventureLogPanel(data, planner, new SlayerAdvisor(data, planner), config, PlannerTest.price, actions);
			p[0].update(a, "Abyssal demons", "Catacombs of Kourend", true);
			find(p[0], JTextField.class).setText("Dragon Slayer II");
			find(p[0], JList.class).setSelectedIndex(0);
		});
		SwingUtilities.invokeAndWait(() -> {
			p[0].setSize(242, 760);
			layout(p[0]);
			BufferedImage img = new BufferedImage(242, 760, BufferedImage.TYPE_INT_RGB);
			p[0].paint(img.getGraphics());
			try
			{
				ImageIO.write(img, "png", new File(dir, "5-sidebar.png"));
			}
			catch (Exception e)
			{
				throw new RuntimeException(e);
			}
		});
		SwingUtilities.invokeAndWait(() -> {
			WindowPreviewTest.click(p[0], "Slayer");
			layout(p[0]);
			BufferedImage img = new BufferedImage(242, 760, BufferedImage.TYPE_INT_RGB);
			p[0].paint(img.getGraphics());
			try
			{
				ImageIO.write(img, "png", new File(dir, "5-sidebar-slayer.png"));
			}
			catch (Exception e)
			{
				throw new RuntimeException(e);
			}
		});
		// the sidebar's My goals tab
		SwingUtilities.invokeAndWait(() -> {
			actions.setMyGoals(java.util.Arrays.asList(new String[]{"quest", "DRAGON_SLAYER_II", "Dragon Slayer II"},
				new String[]{"item", "Ferocious gloves", "Ferocious gloves"}));
			p[0].goalsChanged();
			WindowPreviewTest.click(p[0], "My goals");
			layout(p[0]);
			BufferedImage img = new BufferedImage(242, 760, BufferedImage.TYPE_INT_RGB);
			p[0].paint(img.getGraphics());
			try
			{
				ImageIO.write(img, "png", new File(dir, "5-sidebar-my-goals.png"));
			}
			catch (Exception e)
			{
				throw new RuntimeException(e);
			}
			actions.setMyGoals(new java.util.ArrayList<>());
			p[0].goalsChanged();
			WindowPreviewTest.click(p[0], "Slayer");
			layout(p[0]);
		});

		// the sidebar's whole Slayer page, gear grid included
		SwingUtilities.invokeAndWait(() -> {
			javax.swing.JScrollPane sp = null;
			for (java.awt.Component c : WindowPreviewTest.all(p[0]))
			{
				if (c instanceof javax.swing.JScrollPane && ((javax.swing.JScrollPane) c).getViewport().getView() != null
					&& ((javax.swing.JScrollPane) c).getViewport().getView().getClass().getSimpleName().equals("TrackWidth"))
				{
					sp = (javax.swing.JScrollPane) c;
				}
			}
			java.awt.Component page = sp.getViewport().getView();
			int w = sp.getViewport().getWidth() > 0 ? sp.getViewport().getWidth() : 214;
			for (int i = 0; i < 4; i++)
			{
				page.setSize(w, 10);
				page.setSize(w, page.getPreferredSize().height);
				page.doLayout();
				layout(page);
			}
			BufferedImage img = new BufferedImage(w, page.getHeight(), BufferedImage.TYPE_INT_RGB);
			page.paint(img.getGraphics());
			try
			{
				ImageIO.write(img, "png", new File(dir, "5-sidebar-slayer-full.png"));
			}
			catch (Exception e)
			{
				throw new RuntimeException(e);
			}
		});

		// the on-screen box: the next quest, and a training step with live XP bars
		Route r = planner.planQuest("DRAGON_SLAYER_II", a, PlannerTest.price);
		overlay(new NextStepOverlay.State(r, planner.journey(r, a, PlannerTest.price), a), a, new File(dir, "6-on-screen-next-quest.png"));
		// a goal whose next step is training: the one with the smallest gap
		NextStepOverlay.State training = null;
		int smallest = Integer.MAX_VALUE;
		List<String[]> goals = new java.util.ArrayList<>();
		data.bosses.keySet().forEach(k -> goals.add(new String[]{"boss", k}));
		data.quests.forEach((k, q) -> {
			if (!q.hidden && !a.done.contains(k))
			{
				goals.add(new String[]{"quest", k});
			}
		});
		for (String[] goal : goals)
		{
			Route t = planner.planGoal(goal[0], goal[1], a, PlannerTest.price);
			Route.Journey j = planner.journey(t, a, PlannerTest.price);
			Route.Step first = j.first();
			if (first == null || first.quest != null || first.levels.isEmpty() || first.levels.size() > 2)
			{
				continue;
			}
			int gap = first.levels.values().stream().mapToInt(x -> x[1] - x[0]).sum();
			if (gap >= 3 && gap < smallest)
			{
				smallest = gap;
				training = new NextStepOverlay.State(t, j, a);
			}
		}
		assertNotNull("a goal whose next step is training", training);
		overlay(training, a, new File(dir, "7-on-screen-training.png"));
	}

	private static void overlay(NextStepOverlay.State s, Account a, File f) throws Exception
	{
		PanelComponent panel = new PanelComponent();
		panel.setPreferredSize(new Dimension(200, 0));
		NextStepOverlay.fill(panel, s, sk -> a.xp.getOrDefault(sk, 0));
		BufferedImage img = new BufferedImage(260, 220, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setPaint(new GradientPaint(0, 0, new Color(0x3B4A2E), 260, 220, new Color(0x2A2418)));
		g.fillRect(0, 0, 260, 220);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
		g.setFont(FontManager.getRunescapeFont());
		g.translate(12, 12);
		// the panel sizes its background from the previous frame's layout, as it does in game: draw twice
		Graphics2D scratch = new BufferedImage(260, 220, BufferedImage.TYPE_INT_RGB).createGraphics();
		scratch.setFont(FontManager.getRunescapeFont());
		panel.render(scratch);
		Dimension d = panel.render(g);
		g.dispose();
		ImageIO.write(img.getSubimage(0, 0, Math.min(260, d.width + 24), Math.min(220, d.height + 24)), "png", f);
	}

	private static void layout(Component c)
	{
		c.doLayout();
		if (c instanceof Container)
		{
			for (Component k : ((Container) c).getComponents())
			{
				layout(k);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static <T> T find(Component c, Class<T> type)
	{
		if (type.isInstance(c))
		{
			return (T) c;
		}
		if (c instanceof Container)
		{
			for (Component k : ((Container) c).getComponents())
			{
				T t = find(k, type);
				if (t != null)
				{
					return t;
				}
			}
		}
		return null;
	}
}
