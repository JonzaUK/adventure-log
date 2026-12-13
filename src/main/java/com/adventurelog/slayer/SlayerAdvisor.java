package com.adventurelog.slayer;

import com.adventurelog.data.GameData;
import com.adventurelog.data.Req;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.Planner;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

/**
 * What to know for a Slayer task: can you do it, where you can reach the monsters, which
 * combat style suits them, and gear for that style three ways (yours, within a budget, best in slot).
 * Gear rankings are the Wiki's recommended-equipment tables; this class only picks from them.
 */
public class SlayerAdvisor
{
	public static final List<String> SLOTS = Arrays.asList("weapon", "shield", "head", "body", "legs", "cape", "neck",
		"ammo", "hands", "feet", "ring", "special");

	private final GameData data;
	private final Planner planner;

	public SlayerAdvisor(GameData data, Planner planner)
	{
		this.data = data;
		this.planner = planner;
	}

	/** A boss, in the shape the advice works on: its stats, the gear its strategy page recommends, its requirements. */
	public GameData.SlayerTask asTask(GameData.Boss b)
	{
		GameData.SlayerTask t = new GameData.SlayerTask();
		t.name = b.name;
		t.page = b.strategyPage != null ? b.strategyPage : (b.wiki != null ? b.wiki.replace('_', ' ') : b.name) + "/Strategies";
		t.requires = b.requires;
		t.styles = b.styles;
		List<GameData.Monster> ms = new ArrayList<>();
		for (GameData.Monster m : b.monsters)
		{
			m.offTask = true;
			ms.add(m);
		}
		t.monsters = ms;
		return t;
	}

	public GameData.SlayerTask find(String name)
	{
		if (name == null)
		{
			return null;
		}
		GameData.SlayerTask t = data.tasks.get(name);
		if (t != null)
		{
			return t;
		}
		String n = name.trim().toLowerCase(Locale.ROOT);
		for (GameData.SlayerTask x : data.tasks.values())
		{
			if (x.name.toLowerCase(Locale.ROOT).equals(n))
			{
				return x;
			}
		}
		return null;
	}

	public static class Line
	{
		public final String text;
		public final boolean met;

		Line(String text, boolean met)
		{
			this.text = text;
			this.met = met;
		}
	}

	public enum Access
	{
		OPEN, LOCKED, UNKNOWN
	}

	public static class Place
	{
		public GameData.Location loc;
		public Access access;
		/** For a locked place: the closest set of things still missing. */
		public List<String> missing = new ArrayList<>();
	}

	public static class Slot
	{
		public String slot;
		public String bis;
		/** Levels still needed to wear the best-in-slot item; empty when none (or not known). */
		public List<String> bisNeeds = new ArrayList<>();
		public String yours;
		/** Yours is not on the Wiki's list for this task: picked by stats from what you own. */
		public boolean yoursOffList;
		public String budget;
		public long budgetPrice;
	}

	/** Added-up bonuses of one gear set, for the style's own offence. */
	public static class Build
	{
		public String name;
		public String attackType;
		public int attack;
		public int strength;
		public double magicDamage;
		public int prayer;
		public int speed;
		public int known;
		public int items;
		public Dps.Result dps;
	}

	/** One item swapped into your own set, and what it does to your DPS on the task. */
	public static class Upgrade
	{
		public String item;
		public String slot;
		/** What it replaces in your set (null for an empty slot). */
		public String replaces;
		/** Grand Exchange price, or -1 when it can't be bought there. */
		public long price;
		public boolean owned;
		/** Quest that gives it, for untradeable items you don't own. */
		public String fromQuest;
		/** For ironmen: where else it comes from ("drops from Vorkath", "make it"). */
		public String source;
		public double dps;
		public double gain;
		/** Levels and quests still needed to wear it; empty when you can wear it now. */
		public List<String> needs = new ArrayList<>();
	}

	/** Whether you have a Slayer reward (by name, any letter case), as the game reports it. */
	static boolean hasReward(Account a, String name)
	{
		return a.slayerUnlocks.stream().anyMatch(n -> n.equalsIgnoreCase(name));
	}

	/** One Slayer reward in a points plan. */
	public static class PointsPick
	{
		public GameData.SlayerReward reward;
		/** Bought already (null when the plugin can't tell). */
		public Boolean owned;
		/** For an extension: the task it lengthens, and why it's worth it (or not). */
		public String task;
		public String why;
		/** Tasks until you can afford it on top of the picks before it (0: now); -1 when the master gives no points. */
		public int tasks;
		public boolean recommended;
		double recommendedScore;
	}

	public static class PointsPlan
	{
		public String master;
		public Integer points;
		public Integer streak;
		/** Average points a task from this master, counting the bonus every 10th, 50th, ... task. */
		public double perTask;
		public List<PointsPick> picks = new ArrayList<>();
	}

	/** Points the next n tasks give, from a streak, by a master's table [task, 10th, 50th, 100th, 250th, 1000th]. */
	public static int pointsFor(int[] t, int streak, int n)
	{
		int sum = 0;
		for (int i = 1; i <= n; i++)
		{
			int k = streak + i;
			sum += k % 1000 == 0 ? t[5] : k % 250 == 0 ? t[4] : k % 100 == 0 ? t[3] : k % 50 == 0 ? t[2] : k % 10 == 0 ? t[1] : t[0];
		}
		return sum;
	}

	/**
	 * What to spend Slayer points on with this master: extensions for the tasks you'd keep that come up most
	 * and give the most XP an hour (from block and skip advice), then the master's task unlocks, then the rest
	 * by cost. Each says how many tasks until you can afford it, in that order, from your points and streak.
	 */
	public PointsPlan pointsPlan(String master, Account a, ToLongFunction<String> price)
	{
		PointsPlan p = new PointsPlan();
		p.master = master;
		p.points = a.slayerPoints;
		p.streak = a.slayerStreak;
		int[] table = data.pointsPerTask.get(master);
		if (table != null)
		{
			p.perTask = pointsFor(table, 0, 1000) / 1000.0;
		}
		List<BlockRow> rows = blockAdvice(master, a, price, 6);
		Map<String, GameData.TaskWeight> ws = data.weights.getOrDefault(master, java.util.Collections.emptyMap());
		Set<String> unlocksHere = new java.util.HashSet<>();
		ws.values().forEach(w -> {
			if (w.unlock != null)
			{
				unlocksHere.add(w.unlock.toLowerCase(java.util.Locale.ROOT));
			}
		});
		List<PointsPick> extend = new ArrayList<>();
		List<PointsPick> taskUnlocks = new ArrayList<>();
		List<PointsPick> other = new ArrayList<>();
		for (GameData.SlayerReward r : data.slayerRewards)
		{
			if (r.cost <= 0 || "buy".equals(r.kind))
			{
				continue;
			}
			PointsPick pk = new PointsPick();
			pk.reward = r;
			pk.owned = hasReward(a, r.name) ? Boolean.TRUE : a.slayerRewardsKnown && r.varbit != null ? Boolean.FALSE : null;
			if ("extend".equals(r.kind))
			{
				String notes = r.notes == null ? "" : r.notes.toLowerCase(java.util.Locale.ROOT);
				BlockRow row = rows.stream().filter(x -> notes.contains(x.task.toLowerCase(java.util.Locale.ROOT))
					|| notes.contains(singular(x.task).toLowerCase(java.util.Locale.ROOT))).findFirst().orElse(null);
				if (row == null)
				{
					continue; // this master doesn't give the task
				}
				pk.task = row.task;
				if (!row.assignable)
				{
					pk.why = "you aren't given " + row.task + " yet";
				}
				else if ("block".equals(row.verdict) || "skip".equals(row.verdict))
				{
					pk.why = "you'd " + row.verdict + " " + row.task;
				}
				else if (row.xpHour != null)
				{
					pk.recommended = true;
					pk.why = String.format(java.util.Locale.ENGLISH, "%.0f%% of tasks, ~%,.0f Slayer XP an hour with your gear", 100 * row.chance, row.xpHour);
				}
				else
				{
					pk.why = String.format(java.util.Locale.ENGLISH, "%.0f%% of tasks (no speed estimate)", 100 * row.chance);
				}
				// a value to sort by: how often it comes up times how fast it is; then how often; blocked and
				// not-yet-given tasks last
				pk.recommendedScore = pk.recommended ? 10 + row.chance * row.xpHour : !row.assignable ? -2
					: row.verdict != null ? -1 : row.chance;
				extend.add(pk);
			}
			else if (unlocksHere.contains(r.name.toLowerCase(java.util.Locale.ROOT)))
			{
				pk.why = "adds a task to " + master + "'s list";
				taskUnlocks.add(pk);
			}
			else
			{
				other.add(pk);
			}
		}
		extend.sort((x, y) -> Double.compare(y.recommendedScore, x.recommendedScore));
		other.sort(Comparator.comparingInt(x -> x.reward.cost));
		taskUnlocks.sort(Comparator.comparingInt(x -> x.reward.cost));
		p.picks.addAll(extend);
		p.picks.addAll(taskUnlocks);
		p.picks.addAll(other);
		// tasks until each can be afforded, buying the recommended ones not owned in this order
		int have = a.slayerPoints != null ? a.slayerPoints : 0;
		int spent = 0;
		for (PointsPick pk : p.picks)
		{
			if (Boolean.TRUE.equals(pk.owned))
			{
				continue;
			}
			int need = spent + pk.reward.cost - have;
			pk.tasks = need <= 0 ? 0 : table == null || table[0] <= 0 ? -1 : tasksFor(table, a.slayerStreak != null ? a.slayerStreak : 0, need);
			if (pk.recommended)
			{
				spent += pk.reward.cost;
			}
		}
		return p;
	}

	private static int tasksFor(int[] table, int streak, int points)
	{
		int n = 0;
		int got = 0;
		while (got < points && n < 5000)
		{
			n++;
			got += pointsFor(table, streak + n - 1, 1);
		}
		return n;
	}

	private static String singular(String s)
	{
		return s.endsWith("ies") ? s.substring(0, s.length() - 3) + "y" : s.endsWith("s") ? s.substring(0, s.length() - 1) : s;
	}

	/** One purchase in a budget plan. */
	public static class SpendPick
	{
		public String style;
		public Upgrade upgrade;
		/** DPS in that style before and after buying it. */
		public double before;
		public double after;
		/** Money left after it. */
		public long left;
	}

	/** How to spend a budget on this task: the upgrade with the most DPS per coin first, again and again. */
	public static class SpendPlan
	{
		public long budget;
		public long spent;
		public List<SpendPick> picks = new ArrayList<>();
	}

	public static class Advice
	{
		public List<Build> builds = new ArrayList<>();
		public GameData.SlayerTask task;
		public List<Line> requirements = new ArrayList<>();
		public List<Place> places = new ArrayList<>();
		public GameData.Monster monster;
		public String weakestStyle;
		public String weakness;
		/** The strongest spell of the weak element the player can cast, or the first they can unlock. */
		public String weaknessSpell;
		public String recommendedStyle;
		public List<String> styles = new ArrayList<>();
		public GameData.GearStyle gear;
		public List<Slot> slots = new ArrayList<>();
		public long budgetSpent;
		/** Nothing within the budget beats your own gear, so the budget set is yours. */
		public boolean budgetNoBetter;
		/** One item swapped into your set, best first, one per slot: what raises your DPS on this task. */
		public List<Upgrade> upgrades = new ArrayList<>();
	}

	/** One task of a master's list, for block and skip advice. */
	public static class BlockRow
	{
		public String task;
		public int weight;
		/** Chance of getting it from this master, out of the tasks you can be given (0 when you can't). */
		public double chance;
		/** Whether the task is in the task data (gear, monsters). */
		public boolean known;
		public boolean assignable;
		/** What stops you being given it: missing requirements, or the unlock to buy. */
		public String why;
		/** Slayer XP an hour with your own gear, counting combat time only (null when it can't be worked out). */
		public Double xpHour;
		/** "block", "skip" or null. */
		public String verdict;
	}

	/**
	 * Which of a master's tasks to block and skip. You can be given a task only if you meet its requirements
	 * (and own its unlock); the chance of each is its weight over the total. The slowest tasks for your own
	 * gear (Slayer XP an hour, from the DPS) that come up often are the ones to block; the next few, to skip.
	 * Tasks that need an unlock count only when the game says you have it.
	 */
	public List<BlockRow> blockAdvice(String master, Account a, ToLongFunction<String> price, int blocks)
	{
		Map<String, GameData.TaskWeight> ws = data.weights.get(master);
		List<BlockRow> out = new ArrayList<>();
		if (ws == null)
		{
			return out;
		}
		Set<String> done = planner.impliedDone(a);
		int total = 0;
		for (Map.Entry<String, GameData.TaskWeight> e : ws.entrySet())
		{
			BlockRow r = new BlockRow();
			r.task = e.getKey();
			r.weight = e.getValue().weight;
			GameData.SlayerTask t = data.tasks.get(e.getKey());
			r.known = t != null;
			List<String> missing = new ArrayList<>();
			if (t != null)
			{
				for (Req q : t.requires)
				{
					if (!q.soft && !planner.has(q, a, done))
					{
						missing.add(planner.describe(q));
					}
				}
			}
			if (e.getValue().unlock != null && !hasReward(a, e.getValue().unlock))
			{
				missing.add("the " + e.getValue().unlock + " unlock");
			}
			r.assignable = missing.isEmpty();
			r.why = missing.isEmpty() ? null : "needs " + String.join(", ", missing);
			if (r.assignable)
			{
				total += r.weight;
				if (t != null && !t.monsters.isEmpty())
				{
					// your fastest style: your own gear, or what the budget set would be if you own none for it
					for (GameData.GearStyle st : t.styles)
					{
						try
						{
							Advice ad = advise(t, a, st.style, 0, price);
							for (Build b : ad.builds.subList(0, Math.min(2, ad.builds.size())))
							{
								if (b.dps != null && b.dps.ttk > 0 && ad.monster != null && ad.monster.hp != null)
								{
									double x = ad.monster.hp * 3600 / b.dps.ttk;
									r.xpHour = r.xpHour == null ? x : Math.max(r.xpHour, x);
									break;
								}
							}
						}
						catch (RuntimeException ex)
						{
							// no estimate for this style
						}
					}
				}
			}
			out.add(r);
		}
		for (BlockRow r : out)
		{
			r.chance = r.assignable && total > 0 ? r.weight / (double) total : 0;
		}
		// worst first: often given and slow. A task with no estimate is left alone.
		List<BlockRow> rated = new ArrayList<>();
		out.forEach(r -> {
			if (r.assignable && r.xpHour != null)
			{
				rated.add(r);
			}
		});
		rated.sort(Comparator.comparingDouble(r -> r.xpHour / r.chance));
		for (int i = 0; i < rated.size(); i++)
		{
			rated.get(i).verdict = i < blocks ? "block" : i < blocks + 4 ? "skip" : null;
		}
		out.sort(Comparator.<BlockRow>comparingInt(r -> r.verdict == null ? 2 : "block".equals(r.verdict) ? 0 : 1)
			.thenComparing(r -> !r.assignable)
			.thenComparing(r -> r.xpHour == null)
			.thenComparingDouble(r -> -r.chance));
		return out;
	}

	public Advice advise(GameData.SlayerTask task, Account a, String style, long budget, ToLongFunction<String> price)
	{
		return advise(task, a, style, budget, price, null);
	}

	/** As advise(), with some of your slots set to given items (a budget plan's purchases so far); null empties a slot. */
	private Advice advise(GameData.SlayerTask task, Account a, String style, long budget, ToLongFunction<String> price, Map<String, String> force)
	{
		Advice ad = new Advice();
		ad.task = task;
		Set<String> done = planner.impliedDone(a);
		for (Req r : task.requires)
		{
			ad.requirements.add(new Line(planner.describe(r) + (r.soft ? " (masters can be asked to ignore)" : ""), planner.has(r, a, done)));
		}
		for (GameData.Location l : task.locations)
		{
			ad.places.add(place(l, a, done));
		}
		ad.places.sort(Comparator.comparingInt(p -> p.access.ordinal()));

		ad.monster = mainMonster(task);
		if (ad.monster != null)
		{
			ad.weakestStyle = weakestStyle(ad.monster);
			ad.weakness = ad.monster.weakness == null || "None".equalsIgnoreCase(ad.monster.weakness) ? null
				: capital(ad.monster.weakness) + (ad.monster.weaknessPct != null ? " (+" + ad.monster.weaknessPct + "%)" : "");
			if (ad.weakness != null)
			{
				String el = capital(ad.monster.weakness.toLowerCase(Locale.ROOT));
				GameData.Spell can = null, next = null;
				for (GameData.Spell sp : data.spells)
				{
					if (!sp.element.equals(el))
					{
						continue;
					}
					if (sp.level <= a.level("Magic"))
					{
						can = sp;
					}
					else if (next == null)
					{
						next = sp;
					}
				}
				ad.weaknessSpell = can != null ? can.name + (next != null ? " (" + next.name + " at " + next.level + " Magic)" : "")
					: next != null ? next.name + " at " + next.level + " Magic" : null;
			}
		}
		for (GameData.GearStyle g : task.styles)
		{
			ad.styles.add(g.style);
		}
		ad.gear = pickStyle(task, style, ad);
		ad.recommendedStyle = ad.gear != null ? ad.gear.style : ad.weakestStyle;
		if (ad.gear != null)
		{
			gear(ad, a, budget, price);
			if (force != null)
			{
				force.forEach((slot, item) -> {
					Slot sl = ad.slots.stream().filter(x -> x.slot.equals(slot)).findFirst().orElse(null);
					if (sl == null && item != null)
					{
						sl = new Slot();
						sl.slot = slot;
						ad.slots.add(sl);
					}
					if (sl != null)
					{
						sl.yours = item;
						sl.yoursOffList = item != null;
					}
				});
			}
			String fam = family(ad.gear.style);
			GameData.Spell spell = null;
			for (GameData.Spell sp : data.spells)
			{
				boolean weak = ad.monster != null && ad.monster.weakness != null && sp.element.equalsIgnoreCase(ad.monster.weakness);
				if (sp.level <= a.level("Magic") && sp.damage != null && (spell == null || sp.damage > spell.damage
					|| sp.damage.equals(spell.damage) && weak))
				{
					spell = sp;
				}
			}
			for (int tier = 0; tier < 3; tier++)
			{
				Build b = build(new String[]{"Yours", "Budget", "Best"}[tier], fam, ad.slots, tier);
				if (ad.monster != null && b.items > 0)
				{
					final int t = tier;
					List<String> items = new ArrayList<>();
					ad.slots.forEach(s -> items.add(t == 0 ? s.yours : t == 1 ? s.budget : s.bis));
					b.dps = Dps.of(fam, items, ad.monster, a, b, spell);
				}
				ad.builds.add(b);
			}
			// spending money to hit less hard is never advice: then the budget set is just yours
			Build yours = ad.builds.get(0);
			Build cheap = ad.builds.get(1);
			if (yours.dps != null && cheap.dps != null && cheap.dps.dps < yours.dps.dps)
			{
				ad.slots.forEach(sl -> {
					sl.budget = sl.yours;
					sl.budgetPrice = 0;
				});
				ad.budgetSpent = 0;
				ad.budgetNoBetter = true;
				Build again = build("Budget", fam, ad.slots, 1);
				again.dps = yours.dps;
				ad.builds.set(1, again);
			}
			if (yours.dps != null)
			{
				ad.upgrades = upgrades(ad, a, fam, spell, yours.dps.dps, price);
			}
		}
		return ad;
	}

	/**
	 * Spend a budget on a task: across every combat style it can be fought with, buy the upgrade that adds
	 * the largest share of that style's DPS per coin, then look again with it owned, until nothing you can
	 * wear now fits in what's left. Only Grand Exchange items: an ironman gets an empty plan.
	 */
	public SpendPlan spend(GameData.SlayerTask task, Account a, long budget, ToLongFunction<String> price)
	{
		SpendPlan plan = new SpendPlan();
		plan.budget = budget;
		if (a.ironman || budget <= 0)
		{
			return plan;
		}
		Account acc = a.copy();
		List<String> styles = advise(task, acc, null, 0, price).styles;
		Map<String, Advice> cache = new java.util.HashMap<>();
		// what each style's set looks like after the purchases so far
		Map<String, Map<String, String>> sets = new java.util.HashMap<>();
		long left = budget;
		for (int round = 0; round < 15; round++)
		{
			SpendPick best = null;
			double bestScore = 0;
			// gains are measured against your best style's DPS, so a style you hardly hit with doesn't look better than it is
			double top = 0;
			for (String style : styles)
			{
				Advice ad = cache.computeIfAbsent(style, s -> advise(task, acc, s, 0, price, sets.get(s)));
				if (!ad.builds.isEmpty() && ad.builds.get(0).dps != null)
				{
					top = Math.max(top, ad.builds.get(0).dps.dps);
				}
			}
			for (String style : styles)
			{
				Advice ad = cache.get(style);
				if (ad.builds.isEmpty() || ad.builds.get(0).dps == null || ad.builds.get(0).dps.dps <= 0)
				{
					continue;
				}
				double base = ad.builds.get(0).dps.dps;
				for (Upgrade u : ad.upgrades)
				{
					if (u.owned || u.price <= 0 || u.price > left || !u.needs.isEmpty())
					{
						continue;
					}
					double score = (u.gain / Math.max(top, base)) / Math.max(u.price, 1000);
					if (best == null || score > bestScore)
					{
						best = new SpendPick();
						best.style = style;
						best.upgrade = u;
						best.before = base;
						best.after = u.dps;
						bestScore = score;
					}
				}
			}
			if (best == null)
			{
				break;
			}
			left -= best.upgrade.price;
			best.left = left;
			plan.picks.add(best);
			acc.owned.put(best.upgrade.item, 1);
			acc.bankSeen = true;
			Map<String, String> set = sets.computeIfAbsent(best.style, x -> new java.util.HashMap<>());
			set.put(best.upgrade.slot, best.upgrade.item);
			GameData.Bonuses bought = data.gear.get(best.upgrade.item);
			if (bought != null && "2h".equals(bought.slot))
			{
				set.put("shield", null);
			}
			else if ("shield".equals(best.upgrade.slot))
			{
				// a shield needs a one-handed weapon: if the set's weapon is two-handed, the shield isn't worn
				Advice cur = cache.get(best.style);
				String w = cur.slots.stream().filter(x -> "weapon".equals(x.slot)).map(x -> x.yours).findFirst().orElse(null);
				GameData.Bonuses wb = w == null ? null : data.gear.get(w);
				if (wb != null && "2h".equals(wb.slot))
				{
					set.remove("shield");
				}
			}
			cache.clear(); // what you own changed for every style
		}
		plan.spent = budget - left;
		return plan;
	}

	private Place place(GameData.Location l, Account a, Set<String> done)
	{
		Place p = new Place();
		p.loc = l;
		if (l.access == null)
		{
			p.access = Access.UNKNOWN;
			return p;
		}
		List<String> best = null;
		for (List<Req> set : l.access)
		{
			List<String> miss = set.stream().filter(r -> !planner.has(r, a, done)).map(planner::describe).collect(Collectors.toList());
			if (miss.isEmpty())
			{
				p.access = Access.OPEN;
				return p;
			}
			if (best == null || miss.size() < best.size())
			{
				best = miss;
			}
		}
		p.access = l.access.isEmpty() ? Access.UNKNOWN : Access.LOCKED;
		if (best != null)
		{
			p.missing = best;
		}
		return p;
	}

	/**
	 * Melee, Ranged or Magic: whichever gives the monster the lowest defence roll, (level + 9) * (bonus + 64).
	 * Melee and Ranged are defended with its Defence level, Magic with its Magic level.
	 */
	static String weakestStyle(GameData.Monster m)
	{
		Map<String, Integer> d = m.defence;
		int def = m.defenceLevel != null ? m.defenceLevel : 1;
		int mag = m.magicLevel != null ? m.magicLevel : 1;
		Integer melee = min(d.get("stab"), d.get("slash"), d.get("crush"));
		Integer ranged = min(d.get("range"), d.get("light_range"), d.get("standard_range"), d.get("heavy_range"));
		Integer magic = d.get("magic");
		Map<String, Long> by = new LinkedHashMap<>();
		if (melee != null)
		{
			by.put("Melee", (long) (def + 9) * (melee + 64));
		}
		if (ranged != null)
		{
			by.put("Ranged", (long) (def + 9) * (ranged + 64));
		}
		if (magic != null)
		{
			by.put("Magic", (long) (mag + 9) * (magic + 64));
		}
		return by.entrySet().stream().min(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
	}

	private static Integer min(Integer... xs)
	{
		Integer out = null;
		for (Integer x : xs)
		{
			if (x != null && (out == null || x < out))
			{
				out = x;
			}
		}
		return out;
	}

	private static String family(String style)
	{
		String s = style.toLowerCase(Locale.ROOT);
		return s.startsWith("mag") ? "Magic" : s.startsWith("ran") ? "Ranged" : s.startsWith("mel") ? "Melee" : style;
	}

	private static GameData.GearStyle pickStyle(GameData.SlayerTask t, String wanted, Advice ad)
	{
		if (t.styles.isEmpty())
		{
			return null;
		}
		if (wanted != null)
		{
			for (GameData.GearStyle g : t.styles)
			{
				if (g.style.equals(wanted))
				{
					return g;
				}
			}
		}
		if (ad.weakestStyle != null)
		{
			for (GameData.GearStyle g : t.styles)
			{
				if (family(g.style).equals(ad.weakestStyle))
				{
					return g;
				}
			}
		}
		return t.styles.get(0);
	}

	static String clean(String item)
	{
		int h = item.indexOf('#');
		return h >= 0 ? item.substring(0, h) : item;
	}

	/**
	 * What the account still lacks to use an item: levels from the game's item data ("75 Attack") and
	 * quests the item's Wiki page names ("Recipe for Disaster"). Empty if it can.
	 */
	public List<String> wearNeeds(String item, Account a)
	{
		return wearNeeds(item, a, planner.impliedDone(a));
	}

	public List<String> wearNeeds(String item, Account a, Set<String> done)
	{
		List<String> out = new ArrayList<>();
		for (String q : planner.wearQuests(item))
		{
			if (!done.contains(q) && data.quests.containsKey(q))
			{
				out.add(questName(q));
			}
		}
		Map<String, Integer> req = data.wearReqs.get(item);
		if (req != null)
		{
			req.forEach((skill, level) -> {
				if (a.level(skill) < level)
				{
					out.add(level + " " + skill);
				}
			});
		}
		return out;
	}

	private String questName(String key)
	{
		String n = data.quests.get(key).name;
		return n.startsWith("RFD - ") ? "Recipe for Disaster" : n;
	}

	/** For an untradeable item you don't own: the quests on its route (boss drops, recipes), if any. */
	private List<String> routeNeeds(String item, Account a, ToLongFunction<String> price)
	{
		List<String> out = new ArrayList<>();
		if (a.owns(item) || price.applyAsLong(item) >= 0 || !data.items.containsKey(item))
		{
			return out;
		}
		List<com.adventurelog.plan.Route.QuestStep> todo = planner.planItem(item, a, price).todo();
		if (!todo.isEmpty())
		{
			com.adventurelog.plan.Route.QuestStep last = todo.get(todo.size() - 1);
			out.add(questName(last.key) + (todo.size() > 1 ? " (+" + (todo.size() - 1) + " more quests)" : ""));
		}
		return out;
	}

	private static List<String> names(GameData.GearPick p)
	{
		List<String> out = new ArrayList<>();
		out.add(clean(p.item));
		for (String o : p.or)
		{
			out.add(clean(o));
		}
		return out;
	}

	/** Offence an item adds for a style, from its bonuses; 0 when its stats aren't known. */
	private double score(String item, String style)
	{
		GameData.Bonuses b = data.gear.get(item);
		if (b == null)
		{
			return 0;
		}
		return "Magic".equals(style) ? b.magic + b.mdmg * 3
			: "Ranged".equals(style) ? b.ranged + b.rstr
			: Math.max(b.stab, Math.max(b.slash, b.crush)) + b.str;
	}

	/**
	 * The monster a task is planned for: the one named like the task ("Black demon" for Black demons),
	 * not whichever the Wiki lists first. The Wiki's list also has every boss and quest monster that
	 * counts for the task (Kolodion, Balfrug Kreeyath, Skotizo for black demons).
	 */
	public GameData.Monster mainMonster(GameData.SlayerTask task)
	{
		if (task.monsters.isEmpty())
		{
			return null;
		}
		String t = task.name.toLowerCase(Locale.ROOT);
		List<String> names = new ArrayList<>();
		names.add(t);
		if (t.endsWith("ies"))
		{
			names.add(t.substring(0, t.length() - 3) + "y");
		}
		if (t.endsWith("es"))
		{
			names.add(t.substring(0, t.length() - 2));
		}
		if (t.endsWith("s"))
		{
			names.add(t.substring(0, t.length() - 1));
		}
		for (String n : names)
		{
			for (boolean stats : new boolean[]{true, false})
			{
				for (GameData.Monster m : task.monsters)
				{
					if (m.name != null && m.name.toLowerCase(Locale.ROOT).equals(n) && (!stats || m.combat != null))
					{
						return m;
					}
				}
			}
		}
		// otherwise the monster most of the list is (several versions of one monster count once each)
		Map<String, Integer> count = new HashMap<>();
		task.monsters.forEach(m -> count.merge(String.valueOf(m.name), 1, Integer::sum));
		return task.monsters.stream().filter(m -> m.combat != null)
			.max(java.util.Comparator.comparingInt((GameData.Monster m) -> count.get(String.valueOf(m.name))))
			.orElse(task.monsters.get(0));
	}

	/** The owned item for a slot with the most offence for a style, from the gear data's stats. */
	private String bestOwned(String slot, String style, Account a)
	{
		String best = null;
		double bestScore = 0;
		for (Map.Entry<String, GameData.Bonuses> e : data.gear.entrySet())
		{
			GameData.Bonuses b = e.getValue();
			if (!slot.equals(b.slot) || !a.owns(e.getKey()) || !wearNeeds(e.getKey(), a, data.quests.keySet()).isEmpty())
			{
				continue;
			}
			double score = score(e.getKey(), style);
			if (score > bestScore)
			{
				best = e.getKey();
				bestScore = score;
			}
		}
		return best;
	}

	private void gear(Advice ad, Account a, long budget, ToLongFunction<String> price)
	{
		Set<String> done = planner.impliedDone(a);
		long left = Math.max(0, budget);
		List<String> order = new ArrayList<>(SLOTS);
		for (String s : ad.gear.slots.keySet())
		{
			if (!order.contains(s))
			{
				order.add(s);
			}
		}
		for (String slotName : order)
		{
			List<GameData.GearPick> picks = ad.gear.slots.get(slotName);
			if (picks == null || picks.isEmpty())
			{
				continue;
			}
			Slot s = new Slot();
			s.slot = slotName;
			s.bis = clean(picks.get(0).item);
			s.bisNeeds = wearNeeds(s.bis, a, done);
			for (String r : routeNeeds(s.bis, a, price))
			{
				if (!s.bisNeeds.contains(r))
				{
					s.bisNeeds.add(r);
				}
			}
			int ownedRank = Integer.MAX_VALUE;
			for (int i = 0; i < picks.size() && s.yours == null; i++)
			{
				for (String n : names(picks.get(i)))
				{
					// you own it, so you got past any quest needed to obtain it: only levels matter
					if (a.owns(n) && wearNeeds(n, a, data.quests.keySet()).isEmpty())
					{
						s.yours = n;
						ownedRank = i;
						break;
					}
				}
			}
			// your best owned item for the slot by its stats, when it beats what you own from the Wiki's list
			// (the list can't name every item: Echo boots over listed Climbing boots). Not for weapons,
			// where speed and special effects matter more than the stat total.
			String fam0 = family(ad.gear.style);
			String owned = "weapon".equals(slotName) && s.yours != null ? null : bestOwned(slotName, fam0, a);
			if (owned != null && (s.yours == null || score(owned, fam0) > score(s.yours, fam0)))
			{
				s.yours = owned;
				s.yoursOffList = true;
				ownedRank = picks.size();
				for (int i = 0; i < picks.size(); i++)
				{
					if (names(picks.get(i)).contains(owned))
					{
						ownedRank = i;
						s.yoursOffList = false;
						break;
					}
				}
			}
			// Budget: the best-ranked option you own or can afford with what is left, slots taken
			// weapon first. Untradeable items you do not own cannot be bought, and money is never spent
			// on an item with less offence than the one you already have for the slot.
			s.budget = s.yours;
			for (int i = 0; i < (a.ironman ? 0 : Math.min(ownedRank, picks.size())); i++)
			{
				String cheapest = null;
				long cost = Long.MAX_VALUE;
				for (String n : names(picks.get(i)))
				{
					long p = price.applyAsLong(n);
					if (p >= 0 && p < cost && wearNeeds(n, a, done).isEmpty())
					{
						cost = p;
						cheapest = n;
					}
				}
				if (cheapest != null && cost <= left && !(s.yours != null && score(cheapest, family(ad.gear.style)) <= score(s.yours, family(ad.gear.style))))
				{
					s.budget = cheapest;
					s.budgetPrice = cost;
					left -= cost;
					break;
				}
			}
			ad.budgetSpent += s.budgetPrice;
			ad.slots.add(s);
		}
		// a two-handed weapon leaves no room for a shield, in whichever set it is in
		Slot w = ad.slots.stream().filter(x -> "weapon".equals(x.slot)).findFirst().orElse(null);
		Slot sh = ad.slots.stream().filter(x -> "shield".equals(x.slot)).findFirst().orElse(null);
		if (w != null && sh != null)
		{
			if (twoHanded(w.bis))
			{
				sh.bis = null;
				sh.bisNeeds = new ArrayList<>();
			}
			if (twoHanded(w.yours))
			{
				sh.yours = null;
				sh.yoursOffList = false;
			}
			if (twoHanded(w.budget))
			{
				ad.budgetSpent -= sh.budgetPrice;
				sh.budget = null;
				sh.budgetPrice = 0;
			}
		}
	}

	private boolean twoHanded(String item)
	{
		GameData.Bonuses g = item == null ? null : data.gear.get(item);
		return g != null && "2h".equals(g.slot);
	}

	/**
	 * Every item in the gear data tried in its slot in place of yours (a two-handed weapon also
	 * empties the shield slot), keeping the one that adds the most DPS for each slot. Items you
	 * can't get (untradeable, not owned, from no quest) are left out.
	 */
	private List<Upgrade> upgrades(Advice ad, Account a, String fam, GameData.Spell spell, double base, ToLongFunction<String> price)
	{
		Set<String> done = planner.impliedDone(a);
		Map<String, Upgrade> best = new java.util.LinkedHashMap<>();
		double myScoreFloor = 0;
		for (Map.Entry<String, GameData.Bonuses> e : data.gear.entrySet())
		{
			String n = e.getKey();
			GameData.Bonuses g = e.getValue();
			if (g.slot == null || score(n, fam) <= myScoreFloor && !"weapon".equals(g.slot) && !"2h".equals(g.slot))
			{
				continue;
			}
			String slot = "2h".equals(g.slot) ? "weapon" : g.slot;
			long p = price.applyAsLong(n);
			boolean owned = a.owns(n);
			String quest = null;
			String questKey = null;
			String source = null;
			if (!owned && a.ironman)
			{
				// no Grand Exchange: only what a quest gives, a monster drops or you can make
				GameData.Item it = data.items.get(n);
				List<String> qs = planner.rewardQuests(n);
				if (!qs.isEmpty())
				{
					questKey = qs.stream().filter(done::contains).findFirst().orElse(qs.get(0));
					quest = data.quests.get(questKey).name;
				}
				else if (it != null && !it.drops.isEmpty())
				{
					source = "drops from " + it.drops.get(0);
				}
				else if (it != null && !it.recipes.isEmpty())
				{
					source = "make it";
				}
				else
				{
					continue;
				}
				p = -1;
			}
			else if (!owned && p < 0)
			{
				List<String> qs = planner.rewardQuests(n);
				if (qs.isEmpty())
				{
					continue;
				}
				questKey = qs.stream().filter(done::contains).findFirst().orElse(qs.get(0));
				quest = data.quests.get(questKey).name;
			}
			List<Slot> trial = new ArrayList<>();
			String replaced = null;
			boolean found = false;
			for (Slot sl : ad.slots)
			{
				Slot c = new Slot();
				c.slot = sl.slot;
				c.yours = sl.yours;
				if (sl.slot.equals(slot))
				{
					replaced = sl.yours;
					c.yours = n;
					found = true;
				}
				else if ("2h".equals(g.slot) && "shield".equals(sl.slot))
				{
					c.yours = null;
				}
				trial.add(c);
			}
			if (!found)
			{
				Slot c = new Slot();
				c.slot = slot;
				c.yours = n;
				trial.add(c);
			}
			if (n.equals(replaced))
			{
				continue;
			}
			Build b = build("trial", fam, trial, 0);
			List<String> items = new ArrayList<>();
			trial.forEach(t -> items.add(t.yours));
			Dps.Result r = Dps.of(fam, items, ad.monster, a, b, spell);
			if (r == null || r.dps <= base + 0.005)
			{
				continue;
			}
			Upgrade u = new Upgrade();
			u.item = n;
			u.slot = slot;
			u.replaces = replaced;
			u.price = p;
			u.owned = owned;
			u.fromQuest = quest;
			u.source = source;
			u.dps = r.dps;
			u.gain = r.dps - base;
			u.needs = wearNeeds(n, a, owned ? data.quests.keySet() : done);
			if (questKey != null && !done.contains(questKey) && !u.needs.contains(questName(questKey)))
			{
				u.needs.add(0, questName(questKey));
			}
			// per slot keep the best you can wear now, and separately the best overall if that one is locked
			String key = slot + (u.needs.isEmpty() ? "" : "|locked");
			Upgrade prev = best.get(key);
			if (prev == null || u.gain > prev.gain)
			{
				best.put(key, u);
			}
		}
		List<Upgrade> out = new ArrayList<>(best.values());
		// a locked upgrade is only worth showing when it beats what you can wear now in that slot
		out.removeIf(u -> !u.needs.isEmpty() && best.containsKey(u.slot) && best.get(u.slot).gain >= u.gain);
		out.sort((x, y) -> Double.compare(y.gain, x.gain));
		return out;
	}

	/** Whether the weapon fires this ammo: arrows from bows, bolts from crossbows, javelins from ballistas. */
	boolean ammoFits(String weapon, String ammo)
	{
		GameData.Bonuses w = weapon == null ? null : data.gear.get(weapon);
		if (w == null || w.type == null)
		{
			return true; // not known: count it
		}
		String t = w.type.toLowerCase(java.util.Locale.ROOT);
		String a = ammo.toLowerCase(java.util.Locale.ROOT);
		if (weapon.toLowerCase(java.util.Locale.ROOT).contains("ballista"))
		{
			return a.contains("javelin");
		}
		if (t.equals("bow"))
		{
			return a.contains("arrow");
		}
		if (t.equals("crossbow"))
		{
			return a.contains("bolt");
		}
		if (t.equals("thrown") || t.equals("chinchompas") || t.equals("salamander") || t.startsWith("powered"))
		{
			return false;
		}
		return true; // melee weapons: ammo bonuses don't matter
	}

	private Build build(String name, String fam, List<Slot> slots, int tier)
	{
		Build b = new Build();
		b.name = name;
		int stab = 0, slash = 0, crush = 0;
		String weapon = null;
		for (Slot s : slots)
		{
			if ("weapon".equals(s.slot))
			{
				weapon = tier == 0 ? s.yours : tier == 1 ? s.budget : s.bis;
			}
		}
		for (Slot s : slots)
		{
			String item = tier == 0 ? s.yours : tier == 1 ? s.budget : s.bis;
			if (item == null || "special".equals(s.slot))
			{
				continue;
			}
			b.items++;
			GameData.Bonuses g = data.gear.get(item);
			if (g == null)
			{
				continue;
			}
			b.known++;
			if ("ammo".equals(g.slot) && !ammoFits(weapon, item))
			{
				continue; // a bow can't fire bolts, and a thrown weapon uses no ammo at all
			}
			stab += g.stab;
			slash += g.slash;
			crush += g.crush;
			b.prayer += g.prayer;
			if ("Ranged".equals(fam))
			{
				b.attack += g.ranged;
				b.strength += g.rstr;
			}
			else if ("Magic".equals(fam))
			{
				b.attack += g.magic;
				b.magicDamage += g.mdmg;
			}
			else
			{
				b.strength += g.str;
			}
			if ("weapon".equals(s.slot) || "2h".equals(g.slot))
			{
				// an extending chain mace's Smash style hits every 3 ticks, whatever its listed speed
				// (the Wiki's Module:CombatStyles); its 5-tick Thrust styles are for hitting several targets
				b.speed = "Extending Chain Mace".equalsIgnoreCase(g.type) ? 3 : g.speed;
			}
		}
		if ("Ranged".equals(fam))
		{
			b.attackType = "Ranged";
		}
		else if ("Magic".equals(fam))
		{
			b.attackType = "Magic";
		}
		else
		{
			b.attack = Math.max(stab, Math.max(slash, crush));
			b.attackType = b.attack == slash ? "Slash" : b.attack == stab ? "Stab" : "Crush";
		}
		return b;
	}

	private static String capital(String s)
	{
		return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}
}
