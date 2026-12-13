package com.adventurelog;

import com.adventurelog.data.DataLoader;
import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.History;
import com.adventurelog.plan.Planner;
import com.adventurelog.plan.Route;
import com.adventurelog.ui.NextStepOverlay;
import com.adventurelog.slayer.SlayerAdvisor;
import com.adventurelog.ui.AdventureLogPanel;
import com.adventurelog.ui.PanelActions;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.google.inject.Provides;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Locale;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.Skill;
import net.runelite.api.WorldType;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.StatChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.gameval.DBTableID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.Notifier;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.PluginMessage;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.util.AsyncBufferedImage;
import com.adventurelog.ui.AdventureLogView;
import javax.swing.JFrame;
import net.runelite.client.ui.overlay.worldmap.WorldMapPoint;
import net.runelite.client.ui.overlay.worldmap.WorldMapPointManager;

@Slf4j
@PluginDescriptor(
	name = "Adventure Log",
	description = "Plans the route to a quest, boss or item, and shows where to do your Slayer task and what to wear",
	tags = {"quest", "planner", "route", "requirements", "slayer", "gear"}
)
public class AdventureLogPlugin extends Plugin implements PanelActions
{
	private static final String BANK_KEY = "ownedItems";
	private static final int QUEST_REFRESH_TICKS = 50;
	/** How often live prices are read again (about every 5 minutes). */
	private static final int PRICE_REFRESH_TICKS = 500;
	/**
	 * Live Grand Exchange prices by item name. RuneLite's ItemManager may only be asked on the client
	 * thread, but the planner runs on the Swing thread, so the prices are read here every few minutes.
	 */
	private final Map<String, Long> livePrices = new java.util.concurrent.ConcurrentHashMap<>();
	private int ticksSincePrices = PRICE_REFRESH_TICKS;
	/**
	 * Item params holding wear requirements, in pairs (skill, level): the game's statreq1..7 params
	 * (names from the cache's own param symbols). The skill is a game stat id, the order of {@link Skill}.
	 */
	private static final int[][] STAT_REQ_PARAMS = {{434, 436}, {435, 437}, {191, 613}, {579, 614}, {610, 615}, {611, 616}, {612, 617}};

	/**
	 * Varbits set when every task of a diary is done (RuneLite's names), keyed like quests.json. The data's
	 * own doneVar (from Quest Helper) is set only once the reward is claimed, so a diary counts as done when
	 * either is set, and as "reward not claimed" when only this one is.
	 */
	private static final Map<String, Integer> DIARY_COMPLETE = new HashMap<>();

	static
	{
		DIARY_COMPLETE.put("ARDOUGNE_EASY", VarbitID.ARDOUGNE_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("ARDOUGNE_MEDIUM", VarbitID.ARDOUGNE_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("ARDOUGNE_HARD", VarbitID.ARDOUGNE_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("ARDOUGNE_ELITE", VarbitID.ARDOUGNE_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("DESERT_EASY", VarbitID.DESERT_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("DESERT_MEDIUM", VarbitID.DESERT_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("DESERT_HARD", VarbitID.DESERT_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("DESERT_ELITE", VarbitID.DESERT_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("FALADOR_EASY", VarbitID.FALADOR_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("FALADOR_MEDIUM", VarbitID.FALADOR_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("FALADOR_HARD", VarbitID.FALADOR_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("FALADOR_ELITE", VarbitID.FALADOR_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("FREMENNIK_EASY", VarbitID.FREMENNIK_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("FREMENNIK_MEDIUM", VarbitID.FREMENNIK_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("FREMENNIK_HARD", VarbitID.FREMENNIK_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("FREMENNIK_ELITE", VarbitID.FREMENNIK_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("KANDARIN_EASY", VarbitID.KANDARIN_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("KANDARIN_MEDIUM", VarbitID.KANDARIN_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("KANDARIN_HARD", VarbitID.KANDARIN_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("KANDARIN_ELITE", VarbitID.KANDARIN_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("KOUREND_EASY", VarbitID.KOUREND_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("KOUREND_MEDIUM", VarbitID.KOUREND_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("KOUREND_HARD", VarbitID.KOUREND_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("KOUREND_ELITE", VarbitID.KOUREND_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("LUMBRIDGE_EASY", VarbitID.LUMBRIDGE_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("LUMBRIDGE_MEDIUM", VarbitID.LUMBRIDGE_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("LUMBRIDGE_HARD", VarbitID.LUMBRIDGE_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("LUMBRIDGE_ELITE", VarbitID.LUMBRIDGE_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("MORYTANIA_EASY", VarbitID.MORYTANIA_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("MORYTANIA_MEDIUM", VarbitID.MORYTANIA_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("MORYTANIA_HARD", VarbitID.MORYTANIA_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("MORYTANIA_ELITE", VarbitID.MORYTANIA_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("VARROCK_EASY", VarbitID.VARROCK_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("VARROCK_MEDIUM", VarbitID.VARROCK_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("VARROCK_HARD", VarbitID.VARROCK_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("VARROCK_ELITE", VarbitID.VARROCK_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("WESTERN_EASY", VarbitID.WESTERN_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("WESTERN_MEDIUM", VarbitID.WESTERN_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("WESTERN_HARD", VarbitID.WESTERN_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("WESTERN_ELITE", VarbitID.WESTERN_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("WILDERNESS_EASY", VarbitID.WILDERNESS_DIARY_EASY_COMPLETE);
		DIARY_COMPLETE.put("WILDERNESS_MEDIUM", VarbitID.WILDERNESS_DIARY_MEDIUM_COMPLETE);
		DIARY_COMPLETE.put("WILDERNESS_HARD", VarbitID.WILDERNESS_DIARY_HARD_COMPLETE);
		DIARY_COMPLETE.put("WILDERNESS_ELITE", VarbitID.WILDERNESS_DIARY_ELITE_COMPLETE);
		DIARY_COMPLETE.put("KARAMJA_EASY", VarbitID.ATJUN_EASY_DONE);
		DIARY_COMPLETE.put("KARAMJA_MEDIUM", VarbitID.ATJUN_MED_DONE);
		DIARY_COMPLETE.put("KARAMJA_HARD", VarbitID.ATJUN_HARD_DONE);
		DIARY_COMPLETE.put("KARAMJA_ELITE", VarbitID.KARAMJA_DIARY_ELITE_COMPLETE);
	}

	@Inject
	private Client client;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ItemManager itemManager;

	@Inject
	private ConfigManager configManager;

	@Inject
	private AdventureLogConfig config;

	@Inject
	private Gson gson;

	@Inject
	private ClientThread clientThread;

	@Inject
	private EventBus eventBus;

	@Inject
	private WorldMapPointManager worldMapPointManager;

	@Inject
	private SkillIconManager skillIconManager;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private Notifier notifier;

	private GameData data;
	private NextStepOverlay overlay;
	/** The goal the on-screen box follows: {kind, key}, the last one picked in the panel or window. */
	private volatile String[] pinned;
	private volatile NextStepOverlay.State nextState;
	private AdventureLogPanel panel;
	private AdventureLogView view;
	private JFrame window;
	private SlayerAdvisor advisor;
	private Planner planner;
	/** Item ids of everything seen in the player's containers, by name, for icons. */
	private final Map<String, Integer> seenIds = new java.util.concurrent.ConcurrentHashMap<>();
	private NavigationButton navButton;

	/** Item name -> quantity, per container (bank, worn, inventory). */
	private final Map<Integer, Map<String, Integer>> containers = new HashMap<>();
	private Account account = new Account();
	private boolean dirty;
	private boolean wearReqsRead;
	private boolean questsDirty;
	private int ticksSinceQuests;
	private String task;
	private String taskArea;
	private String lastSnapshot = "";

	@Provides
	AdventureLogConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(AdventureLogConfig.class);
	}

	@Override
	protected void startUp() throws Exception
	{
		data = DataLoader.load(gson);
		planner = new Planner(data);
		advisor = new SlayerAdvisor(data, planner);
		panel = new AdventureLogPanel(data, planner, advisor, config, this::price, this);
		navButton = NavigationButton.builder()
			.tooltip("Adventure Log")
			.icon(icon())
			.priority(7)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navButton);
		panel.onGoal = this::pin;
		String p = goalSetting("pinnedGoal");
		pinned = p != null && p.contains("\t") ? p.split("\t", 2) : null;
		overlay = new NextStepOverlay(() -> nextState, config::showNextStep, this::liveXp);
		overlayManager.add(overlay);
		if (client.getGameState() == GameState.LOGGED_IN)
		{
			loadSavedItems();
			dirty = questsDirty = true;
		}
	}

	/** Goals are kept per account (RuneScape profile) when logged in, else in the plugin's own settings. */
	private String goalSetting(String key)
	{
		String v = configManager.getRSProfileKey() != null ? configManager.getRSProfileConfiguration(AdventureLogConfig.GROUP, key) : null;
		return v != null ? v : configManager.getConfiguration(AdventureLogConfig.GROUP, key);
	}

	private void setGoalSetting(String key, String value)
	{
		if (configManager.getRSProfileKey() != null)
		{
			configManager.setRSProfileConfiguration(AdventureLogConfig.GROUP, key, value);
		}
		else
		{
			configManager.setConfiguration(AdventureLogConfig.GROUP, key, value);
		}
	}

	@Override
	protected void shutDown()
	{
		clientToolbar.removeNavigation(navButton);
		overlayManager.remove(overlay);
		overlay = null;
		nextState = null;
		worldMapPointManager.removeIf(TaskMapPoint.class::isInstance);
		containers.clear();
		account = new Account();
		task = null;
		lastSnapshot = "";
		panel = null;
		JFrame w = window;
		window = null;
		view = null;
		if (w != null)
		{
			SwingUtilities.invokeLater(w::dispose);
		}
	}

	private Integer itemId(String name)
	{
		Integer id = seenIds.get(name);
		if (id == null)
		{
			GameData.Bonuses b = data.gear.get(name);
			if (b != null && b.id != null)
			{
				id = b.id;
			}
		}
		if (id == null)
		{
			GameData.Price p = data.prices.get(name);
			if (p != null)
			{
				id = p.id;
			}
		}
		return id;
	}

	@Override
	public BufferedImage itemImage(String item, Runnable onLoaded)
	{
		Integer id = data == null || item == null ? null : itemId(item);
		if (id == null || id <= 0)
		{
			return null;
		}
		AsyncBufferedImage img = itemManager.getImage(id);
		img.onLoaded(() -> SwingUtilities.invokeLater(onLoaded));
		return img;
	}

	@Override
	public BufferedImage skillIcon(String skill)
	{
		try
		{
			return skillIconManager.getSkillImage(Skill.valueOf(skill.toUpperCase(Locale.ROOT)), true);
		}
		catch (IllegalArgumentException e)
		{
			return null;
		}
	}

	@Override
	public void openWindow()
	{
		if (data == null)
		{
			return;
		}
		if (window == null)
		{
			view = new AdventureLogView(data, planner, advisor, config, this::price, this);
			view.update(account, task, taskArea);
			String last = goalSetting("lastGoal");
			if (last != null)
			{
				view.selectGoal(last);
			}
			view.onGoal = g -> {
				setGoalSetting("lastGoal", g[2]);
				pin(g);
			};
			window = AdventureLogView.frame(view, icon());
		}
		view.showTab(0);
		window.setVisible(true);
		window.toFront();
	}

	// ---- progress log: kept per account in its RuneLite profile settings, never sent anywhere

	private static final String HISTORY_KEY = "history";
	private static final String HISTORY_BASE_KEY = "historyBase";
	private static final String PROGRESS_KEY = "goalProgress";
	private final Object historyLock = new Object();
	private String historyProfile;
	private List<History.Entry> historyLog = new java.util.ArrayList<>();
	private Map<String, java.util.TreeMap<Long, Integer>> progressLog = new HashMap<>();
	private History.Base historyBase;

	/** Load this account's log when the profile changes. Holds historyLock. */
	private boolean historyLoaded()
	{
		String profile = configManager.getRSProfileKey();
		if (profile == null)
		{
			return false;
		}
		if (!profile.equals(historyProfile))
		{
			historyProfile = profile;
			try
			{
				List<History.Entry> log = gson.fromJson(configManager.getRSProfileConfiguration(AdventureLogConfig.GROUP, HISTORY_KEY),
					new TypeToken<List<History.Entry>>(){}.getType());
				Map<String, java.util.TreeMap<Long, Integer>> prog = gson.fromJson(configManager.getRSProfileConfiguration(AdventureLogConfig.GROUP, PROGRESS_KEY),
					new TypeToken<Map<String, java.util.TreeMap<Long, Integer>>>(){}.getType());
				historyLog = log != null ? new java.util.ArrayList<>(log) : new java.util.ArrayList<>();
				progressLog = prog != null ? new HashMap<>(prog) : new HashMap<>();
				historyBase = gson.fromJson(configManager.getRSProfileConfiguration(AdventureLogConfig.GROUP, HISTORY_BASE_KEY), History.Base.class);
			}
			catch (RuntimeException e)
			{
				// a damaged setting starts the log again
				historyLog = new java.util.ArrayList<>();
				progressLog = new HashMap<>();
				historyBase = null;
			}
		}
		return true;
	}

	/** Compare the account with the last read and log what was finished, including anything done while away. */
	private void logProgress(Account a)
	{
		// until the client has the stats, every level reads 1 or 0
		if (a.levels.getOrDefault("Hitpoints", 0) < 10)
		{
			return;
		}
		synchronized (historyLock)
		{
			if (!historyLoaded())
			{
				return;
			}
			List<History.Entry> add = History.diff(historyBase, a, data, System.currentTimeMillis());
			History.Base now = History.Base.of(a);
			boolean changed = historyBase == null || !historyBase.levels.equals(now.levels) || !historyBase.done.equals(now.done);
			historyBase = now;
			if (add != null && !add.isEmpty())
			{
				historyLog = History.append(historyLog, add);
				configManager.setRSProfileConfiguration(AdventureLogConfig.GROUP, HISTORY_KEY, gson.toJson(historyLog));
			}
			if (changed)
			{
				configManager.setRSProfileConfiguration(AdventureLogConfig.GROUP, HISTORY_BASE_KEY, gson.toJson(historyBase));
			}
		}
	}

	@Override
	public List<History.Entry> history()
	{
		synchronized (historyLock)
		{
			return historyLoaded() ? new java.util.ArrayList<>(historyLog) : List.of();
		}
	}

	@Override
	public void recordProgress(String goal, int pct)
	{
		synchronized (historyLock)
		{
			if (historyLoaded() && History.record(progressLog, goal, pct, System.currentTimeMillis()))
			{
				configManager.setRSProfileConfiguration(AdventureLogConfig.GROUP, PROGRESS_KEY, gson.toJson(progressLog));
			}
		}
	}

	@Override
	public Integer progressBefore(String goal, int days)
	{
		synchronized (historyLock)
		{
			return historyLoaded() ? History.before(progressLog, goal, days, System.currentTimeMillis()) : null;
		}
	}

	/** Empty the progress log (from the window's "Clear the log" link). */
	@Override
	public void clearHistory()
	{
		synchronized (historyLock)
		{
			if (historyLoaded())
			{
				historyLog = new java.util.ArrayList<>();
				progressLog = new HashMap<>();
				configManager.unsetRSProfileConfiguration(AdventureLogConfig.GROUP, HISTORY_KEY);
				configManager.unsetRSProfileConfiguration(AdventureLogConfig.GROUP, PROGRESS_KEY);
			}
		}
	}

	@Override
	public List<String[]> myGoals()
	{
		String v = goalSetting("myGoals");
		List<String[]> out = new java.util.ArrayList<>();
		if (v != null)
		{
			for (String line : v.split("\n"))
			{
				String[] f = line.split("\t");
				if (f.length == 3)
				{
					out.add(f);
				}
			}
		}
		return out;
	}

	@Override
	public void setMyGoals(List<String[]> goals)
	{
		StringBuilder b = new StringBuilder();
		goals.forEach(g -> b.append(b.length() > 0 ? "\n" : "").append(g[0]).append('\t').append(g[1]).append('\t').append(g[2]));
		setGoalSetting("myGoals", b.toString());
		// keep the other view's list in step, and the on-screen box if it follows the list
		SwingUtilities.invokeLater(() -> {
			if (panel != null)
			{
				panel.goalsChanged();
			}
			if (view != null)
			{
				view.goalsChanged();
			}
			if (pinned != null && "multi".equals(pinned[0]))
			{
				planNextStep(account, false);
			}
		});
	}

	/** Follow a goal on screen: {kind, key, ...} as the panel and window give it. Runs on the Swing thread. */
	private void pin(String[] g)
	{
		if (pinned != null && pinned[0].equals(g[0]) && pinned[1].equals(g[1]))
		{
			return;
		}
		pinned = new String[]{g[0], g[1]};
		setGoalSetting("pinnedGoal", g[0] + "\t" + g[1]);
		planNextStep(account, false);
	}

	/**
	 * Work out the pinned goal's plan for the on-screen box, and say so when the step it showed is done.
	 * Runs on the Swing thread, like the panel's own planning.
	 */
	private void planNextStep(Account a, boolean notify)
	{
		String[] g = pinned;
		if (g == null || data == null)
		{
			nextState = null;
			return;
		}
		NextStepOverlay.State before = nextState;
		Route r;
		if ("multi".equals(g[0]))
		{
			List<String[]> pairs = new java.util.ArrayList<>();
			myGoals().forEach(m -> pairs.add(new String[]{m[0], m[1]}));
			if (pairs.isEmpty())
			{
				nextState = null;
				return;
			}
			r = planner.planGoals(pairs, a, this::price);
		}
		else
		{
			r = planner.planGoal(g[0], g[1], a, this::price);
		}
		Route.Journey j = planner.journey(r, a, this::price);
		nextState = new NextStepOverlay.State(r, j, a);
		recordProgress(r.goal, r.percent(a));
		checkReadyGoals(a, notify);
		Route.Step was = before != null && before.route.goal.equals(r.goal) ? before.journey.first() : null;
		if (notify && was != null && stepDone(was, a))
		{
			Route.Step now = j.first();
			notifier.notify(config.notifyNextStep(), "Adventure Log: " + was.text() + " done. "
				+ (now == null ? "You meet every requirement for " + r.goal + "." : "Next: " + now.text() + "."));
		}
	}

	/** Goals that were ready last time; null until the first check after logging in, which only sets it. */
	private java.util.Set<String> readyGoals;

	/** Tell the player when one of their goals turns from not ready into something they can do now. */
	private void checkReadyGoals(Account a, boolean notify)
	{
		List<String[]> watch = new java.util.ArrayList<>(myGoals());
		String[] p = pinned;
		if (p != null && !"multi".equals(p[0]))
		{
			GameData.Quest q = data.quests.get(p[1]);
			watch.add(new String[]{p[0], p[1], q != null ? q.name : p[1]});
		}
		java.util.Set<String> now = new java.util.HashSet<>();
		for (String[] g : watch)
		{
			try
			{
				if (planner.readyNow(g[0], g[1], a, this::price))
				{
					now.add(g[0] + "\t" + g[1]);
					if (notify && readyGoals != null && !readyGoals.contains(g[0] + "\t" + g[1]))
					{
						String name = g.length > 2 ? g[2] : g[1];
						notifier.notify(config.notifyGoalReady(), "Adventure Log: you can now " + ("quest".equals(g[0]) || "diary".equals(g[0])
							? "do " : "boss".equals(g[0]) ? "fight " : "get ") + name + ".");
					}
				}
			}
			catch (RuntimeException e)
			{
				// a goal the data can't plan is skipped
			}
		}
		readyGoals = now;
	}

	private static boolean stepDone(Route.Step s, Account a)
	{
		if (s.quest != null)
		{
			return "start".equals(s.kind) ? a.started.contains(s.quest.key) || a.done.contains(s.quest.key) : a.done.contains(s.quest.key);
		}
		if ("combat".equals(s.kind) && s.levels.isEmpty())
		{
			return Planner.combatLevel(a) >= s.need;
		}
		if ("item".equals(s.kind))
		{
			return a.owns(s.item.item);
		}
		if ("kill".equals(s.kind))
		{
			return false; // kill counts aren't read; the step goes when its goal or item is reached
		}
		return s.levels.entrySet().stream().allMatch(e -> a.level(e.getKey()) >= e.getValue()[1]);
	}

	/** XP in a skill right now; the overlay draws on the client thread, where this may be read. */
	private int liveXp(String skill)
	{
		try
		{
			return client.getSkillExperience(Skill.valueOf(skill.toUpperCase(Locale.ROOT)));
		}
		catch (IllegalArgumentException e)
		{
			return account.xp.getOrDefault(skill, 0);
		}
	}

	/** Grand Exchange price (live when read, else the generator's snapshot), or -1 for an item that cannot be traded. Any thread. */
	private long price(String name)
	{
		GameData.Price p = data.prices.get(name);
		if (p == null)
		{
			return -1;
		}
		Long live = livePrices.get(name);
		return live != null ? live : p.price;
	}

	/** Read every live price the planner may ask for. Client thread only. */
	private void refreshPrices()
	{
		for (Map.Entry<String, GameData.Price> e : data.prices.entrySet())
		{
			long v = itemManager.getItemPrice(e.getValue().id);
			if (v > 0)
			{
				livePrices.put(e.getKey(), v);
			}
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged e)
	{
		if (e.getGameState() == GameState.LOGGED_IN)
		{
			loadSavedItems();
			// this account's own goals
			String p = goalSetting("pinnedGoal");
			pinned = p != null && p.contains("\t") ? p.split("\t", 2) : pinned;
			SwingUtilities.invokeLater(() -> {
				if (panel != null)
				{
					panel.goalsChanged();
				}
				if (view != null)
				{
					view.goalsChanged();
				}
			});
			dirty = questsDirty = true;
		}
		else if (e.getGameState() == GameState.LOGIN_SCREEN)
		{
			containers.clear();
			readyGoals = null;
			task = null;
			nextState = null; // a different account may log in next
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged e)
	{
		if (AdventureLogConfig.GROUP.equals(e.getGroup()))
		{
			dirty = true; // lamp and gear settings change the plans
		}
	}

	@Subscribe
	public void onStatChanged(StatChanged e)
	{
		// fires on every XP drop: only a new level changes a route
		Integer had = account.levels.get(e.getSkill().getName());
		if (had == null || had != e.getLevel())
		{
			dirty = true;
		}
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged e)
	{
		int varp = e.getVarpId();
		if (varp == VarPlayerID.SLAYER_TARGET || varp == VarPlayerID.SLAYER_COUNT || varp == VarPlayerID.SLAYER_AREA
			|| varp == VarPlayerID.QP || e.getVarbitId() == VarbitID.SLAYER_TARGET_BOSSID || e.getVarbitId() == VarbitID.SLAYER_POINTS)
		{
			dirty = true;
		}
		if (varp == VarPlayerID.QP)
		{
			questsDirty = true; // quest points only change when a quest does
		}
	}

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged e)
	{
		int id = e.getContainerId();
		if (id != InventoryID.BANK && id != InventoryID.WORN && id != InventoryID.INV)
		{
			return;
		}
		Map<String, Integer> now = names(e.getItemContainer());
		if (now.equals(containers.get(id)))
		{
			return;
		}
		containers.put(id, now);
		if (id == InventoryID.BANK)
		{
			account.bankSeen = true;
			configManager.setRSProfileConfiguration(AdventureLogConfig.GROUP, BANK_KEY, gson.toJson(containers.get(id)));
		}
		dirty = true;
	}

	@Subscribe
	public void onGameTick(GameTick t)
	{
		if (++ticksSincePrices >= PRICE_REFRESH_TICKS)
		{
			ticksSincePrices = 0;
			refreshPrices();
		}
		if (++ticksSinceQuests >= QUEST_REFRESH_TICKS)
		{
			questsDirty = true;
		}
		boolean force = false;
		if (!wearReqsRead)
		{
			readWearRequirements();
			dirty = force = true;
		}
		if (!dirty && !questsDirty)
		{
			return;
		}
		Account a = readAccount(questsDirty);
		String current = readTask();
		String area = current == null ? null : readTaskArea();
		boolean newTask = current != null && !current.equals(task);
		task = current;
		taskArea = area;
		dirty = questsDirty = false;
		account = a;
		logProgress(a);
		// the regular quest check finds nothing new most of the time: only redraw when something changed
		String snap = snapshot(a, current, area);
		if (!force && snap.equals(lastSnapshot))
		{
			return;
		}
		lastSnapshot = snap;
		AdventureLogPanel p = panel;
		if (p != null)
		{
			SwingUtilities.invokeLater(() -> {
				p.update(a, current, area, newTask && config.followTask());
				planNextStep(a, true);
				AdventureLogView v = view;
				if (v != null)
				{
					v.update(a, current, area);
				}
			});
		}
	}

	/** Everything a route depends on, to tell whether a fresh read changed anything. */
	private static final int[] CA_VARPS = {
		VarPlayerID.CA_TASK_COMPLETED_0, VarPlayerID.CA_TASK_COMPLETED_1, VarPlayerID.CA_TASK_COMPLETED_2,
		VarPlayerID.CA_TASK_COMPLETED_3, VarPlayerID.CA_TASK_COMPLETED_4, VarPlayerID.CA_TASK_COMPLETED_5,
		VarPlayerID.CA_TASK_COMPLETED_6, VarPlayerID.CA_TASK_COMPLETED_7, VarPlayerID.CA_TASK_COMPLETED_8,
		VarPlayerID.CA_TASK_COMPLETED_9, VarPlayerID.CA_TASK_COMPLETED_10, VarPlayerID.CA_TASK_COMPLETED_11,
		VarPlayerID.CA_TASK_COMPLETED_12, VarPlayerID.CA_TASK_COMPLETED_13, VarPlayerID.CA_TASK_COMPLETED_14,
		VarPlayerID.CA_TASK_COMPLETED_15, VarPlayerID.CA_TASK_COMPLETED_16, VarPlayerID.CA_TASK_COMPLETED_17,
		VarPlayerID.CA_TASK_COMPLETED_18, VarPlayerID.CA_TASK_COMPLETED_19, VarPlayerID.CA_TASK_COMPLETED_20,
	};

	private static String snapshot(Account a, String task, String area)
	{
		return new java.util.TreeMap<>(a.levels) + "|" + new java.util.TreeSet<>(a.done) + "|" + new java.util.TreeSet<>(a.started) + "|" + new java.util.TreeSet<>(a.unclaimed)
			+ "|" + a.qp + "|" + a.kudos + "|" + a.ironman + "|" + a.members + "|" + a.lamps + "|" + a.rigour + a.augury + a.dpsPrayers + a.dpsPotions + a.boosts + "|" + a.slayerPoints + "|" + a.slayerStreak + "|" + new java.util.TreeSet<>(a.slayerUnlocks) + "|" + a.caPoints + "|" + a.caDone.size() + "|" + a.bankSeen + "|" + new java.util.TreeMap<>(a.owned)
			+ "|" + task + "|" + area;
	}

	private Map<String, Integer> names(ItemContainer c)
	{
		Map<String, Integer> out = new HashMap<>();
		if (c == null)
		{
			return out;
		}
		for (Item it : c.getItems())
		{
			if (it.getId() <= 0 || it.getQuantity() <= 0)
			{
				continue;
			}
			int id = itemManager.canonicalize(it.getId());
			String n = itemManager.getItemComposition(id).getName();
			seenIds.putIfAbsent(n, id);
			out.merge(n, it.getQuantity(), Integer::sum);
		}
		return out;
	}

	private void loadSavedItems()
	{
		String saved = configManager.getRSProfileConfiguration(AdventureLogConfig.GROUP, BANK_KEY);
		if (saved != null && !containers.containsKey(InventoryID.BANK))
		{
			try
			{
				Map<String, Integer> m = gson.fromJson(saved, new TypeToken<Map<String, Integer>>(){}.getType());
				if (m != null)
				{
					containers.put(InventoryID.BANK, m);
					account.bankSeen = true;
				}
			}
			catch (RuntimeException ex)
			{
				log.debug("Ignoring unreadable saved bank", ex);
			}
		}
	}

	/** Runs on the client thread (game tick). */
	private Account readAccount(boolean quests)
	{
		Account a = new Account();
		// a free-to-play account can't log into a members world, and has no membership days left
		a.members = client.getWorldType().contains(WorldType.MEMBERS) || client.getVarpValue(VarPlayerID.ACCOUNT_CREDIT) > 0;
		a.lamps = config.lampUse() == AdventureLogConfig.LampUse.NONE ? "none"
			: config.lampUse() == AdventureLogConfig.LampUse.SKILL ? config.lampSkill().getName() : "auto";
		for (Skill s : Skill.values())
		{
			if ("Overall".equals(s.getName()))
			{
				continue;
			}
			a.levels.put(s.getName(), client.getRealSkillLevel(s));
			a.xp.put(s.getName(), client.getSkillExperience(s));
		}
		if (quests || account.done.isEmpty())
		{
			Map<Integer, String> byId = new HashMap<>();
			for (Map.Entry<String, GameData.Quest> e : data.quests.entrySet())
			{
				if (e.getValue().gameId != null)
				{
					byId.put(e.getValue().gameId, e.getKey());
				}
			}
			for (Quest q : Quest.values())
			{
				String key = byId.get(q.getId());
				if (key == null)
				{
					continue;
				}
				QuestState st = q.getState(client);
				if (st == QuestState.FINISHED)
				{
					a.done.add(key);
				}
				else if (st == QuestState.IN_PROGRESS)
				{
					a.started.add(key);
				}
			}
			for (Map.Entry<String, GameData.Quest> e : data.quests.entrySet())
			{
				GameData.DoneVar v = e.getValue().doneVar;
				if (v == null)
				{
					continue;
				}
				int now = "varp".equals(v.kind) ? client.getVarpValue(v.id) : client.getVarbitValue(v.id);
				Integer complete = DIARY_COMPLETE.get(e.getKey());
				boolean tasksDone = complete != null && client.getVarbitValue(complete) >= 1;
				if (now >= v.value || tasksDone)
				{
					a.done.add(e.getKey());
					if (now < v.value)
					{
						a.unclaimed.add(e.getKey());
					}
				}
				else if (now > 0 && !"diary".equals(e.getValue().kind))
				{
					a.started.add(e.getKey());
				}
			}
			ticksSinceQuests = 0;
		}
		else
		{
			a.done.addAll(account.done);
			a.started.addAll(account.started);
			a.unclaimed.addAll(account.unclaimed);
		}
		a.qp = client.getVarpValue(VarPlayerID.QP);
		a.kudos = client.getVarbitValue(VarbitID.VM_KUDOS);
		a.rigour = client.getVarbitValue(VarbitID.PRAYER_RIGOUR_UNLOCKED) > 0;
		a.augury = client.getVarbitValue(VarbitID.PRAYER_AUGURY_UNLOCKED) > 0;
		// Combat Achievements: one bit per task id, 32 to a variable
		for (int v = 0; v < CA_VARPS.length; v++)
		{
			int bits = client.getVarpValue(CA_VARPS[v]);
			for (int b = 0; b < 32; b++)
			{
				if ((bits & (1 << b)) != 0)
				{
					a.caDone.add(v * 32 + b);
				}
			}
		}
		a.caPoints = client.getVarbitValue(VarbitID.CA_POINTS);
		a.slayerPoints = client.getVarbitValue(VarbitID.SLAYER_POINTS);
		a.slayerStreak = client.getVarbitValue(VarbitID.SLAYER_TASKS_COMPLETED);
		a.slayerUnlocks.clear();
		for (GameData.SlayerReward r : data.slayerRewards)
		{
			if (r.varbit != null && client.getVarbitValue(r.varbit) > 0)
			{
				a.slayerUnlocks.add(r.name);
			}
		}
		a.slayerRewardsKnown = true;
		a.dpsPrayers = config.dpsPrayers();
		a.dpsPotions = config.dpsPotions();
		a.boosts = config.useBoosts();
		a.ironman = client.getVarbitValue(VarbitID.IRONMAN) > 0;
		for (Map<String, Integer> c : containers.values())
		{
			c.forEach((k, v) -> a.owned.merge(k, v, Integer::sum));
		}
		a.bankSeen = containers.containsKey(InventoryID.BANK);
		return a;
	}

	/** The current Slayer task's name, looked up the same way as RuneLite's Slayer plugin. Null when none. */
	private String readTask()
	{
		if (client.getVarpValue(VarPlayerID.SLAYER_COUNT) <= 0)
		{
			return null;
		}
		int taskId = client.getVarpValue(VarPlayerID.SLAYER_TARGET);
		int row;
		if (taskId == 98) // boss task
		{
			List<Integer> rows = client.getDBRowsByValue(DBTableID.SlayerTaskSublist.ID, DBTableID.SlayerTaskSublist.COL_TASK_SUBTABLE_ID,
				0, client.getVarbitValue(VarbitID.SLAYER_TARGET_BOSSID));
			if (rows.isEmpty())
			{
				return null;
			}
			row = (Integer) client.getDBTableField(rows.get(0), DBTableID.SlayerTaskSublist.COL_TASK, 0)[0];
		}
		else
		{
			List<Integer> rows = client.getDBRowsByValue(DBTableID.SlayerTask.ID, DBTableID.SlayerTask.COL_ID, 0, taskId);
			if (rows.isEmpty())
			{
				return null;
			}
			row = rows.get(0);
		}
		return (String) client.getDBTableField(row, DBTableID.SlayerTask.COL_NAME_UPPERCASE, 0)[0];
	}

	/** Wear requirements of every recommended gear item, from the game's item data (client thread). */
	private void readWearRequirements()
	{
		wearReqsRead = true;
		Skill[] skills = Skill.values();
		for (Map.Entry<String, GameData.Bonuses> e : data.gear.entrySet())
		{
			readWear(e.getKey(), e.getValue().id, skills);
		}
		// items you can pick as a goal, and anything a quest unlocks for wearing
		for (Map.Entry<String, GameData.Price> e : data.prices.entrySet())
		{
			if (!data.wearReqs.containsKey(e.getKey()) && (data.items.containsKey(e.getKey()) || data.wearQuests.containsKey(e.getKey())))
			{
				readWear(e.getKey(), e.getValue().id, skills);
			}
		}
		log.debug("Read wear requirements for {} items", data.wearReqs.size());
	}

	private void readWear(String name, Integer id, Skill[] skills)
	{
		if (id == null || id <= 0)
		{
			return;
		}
		ItemComposition item = itemManager.getItemComposition(id);
		Map<String, Integer> req = new HashMap<>();
		for (int[] p : STAT_REQ_PARAMS)
		{
			int skill = item.getIntValue(p[0]);
			int level = item.getIntValue(p[1]);
			if (level > 1 && skill >= 0 && skill < skills.length && !"Overall".equals(skills[skill].getName()))
			{
				req.merge(skills[skill].getName(), level, Math::max);
			}
		}
		data.wearReqs.put(name, req);
	}

	/** The area Konar assigned the task in, or null. */
	private String readTaskArea()
	{
		int areaId = client.getVarpValue(VarPlayerID.SLAYER_AREA);
		if (areaId <= 0)
		{
			return null;
		}
		List<Integer> rows = client.getDBRowsByValue(DBTableID.SlayerArea.ID, DBTableID.SlayerArea.COL_AREA_ID, 0, areaId);
		return rows.isEmpty() ? null : (String) client.getDBTableField(rows.get(0), DBTableID.SlayerArea.COL_AREA_NAME_IN_HELPER, 0)[0];
	}

	@Override
	public void showOnMap(String taskName, List<SlayerAdvisor.Place> places)
	{
		List<TaskMapPoint> points = new ArrayList<>();
		for (SlayerAdvisor.Place p : places)
		{
			int[] c = AdventureLogPanel.centre(p.loc);
			if (c == null)
			{
				continue;
			}
			String state = p.access == SlayerAdvisor.Access.OPEN ? "" : p.access == SlayerAdvisor.Access.LOCKED
				? " (locked: needs " + String.join(", ", p.missing) + ")" : " (access not known)";
			points.add(new TaskMapPoint(new WorldPoint(c[0], c[1], p.loc.plane), MAP_ICONS[p.access.ordinal()],
				taskName + ": " + p.loc.name + state));
		}
		clientThread.invokeLater(() -> {
			worldMapPointManager.removeIf(TaskMapPoint.class::isInstance);
			points.forEach(worldMapPointManager::add);
		});
	}

	@Override
	public void pathTo(int x, int y, int plane)
	{
		Map<String, Object> data = new HashMap<>();
		data.put("target", new WorldPoint(x, y, plane));
		clientThread.invokeLater(() -> eventBus.post(new PluginMessage("shortestpath", "path", data)));
	}

	/** A world map marker for a Slayer location; its own class so the plugin can remove just its own markers. */
	private static final class TaskMapPoint extends WorldMapPoint
	{
		TaskMapPoint(WorldPoint where, BufferedImage image, String tooltip)
		{
			super(where, image);
			setTooltip(tooltip);
			setName(tooltip);
			setJumpOnClick(true);
			setSnapToEdge(true);
		}
	}

	private static final BufferedImage[] MAP_ICONS = {dot(new Color(0x4CAF50)), dot(new Color(0xE05040)), dot(new Color(0x9E9E9E))};

	private static BufferedImage dot(Color c)
	{
		BufferedImage img = new BufferedImage(14, 14, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(Color.BLACK);
		g.fillOval(0, 0, 14, 14);
		g.setColor(c);
		g.fillOval(2, 2, 10, 10);
		g.dispose();
		return img;
	}

	private static BufferedImage icon()
	{
		BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(0x8B5A2B));
		g.fillRoundRect(2, 1, 12, 14, 3, 3);
		g.setColor(new Color(0xE8C66A));
		g.fillRect(4, 3, 8, 10);
		g.setColor(new Color(0x5A3A1A));
		for (int y = 5; y <= 11; y += 3)
		{
			g.drawLine(5, y, 10, y);
		}
		g.dispose();
		return img;
	}
}
