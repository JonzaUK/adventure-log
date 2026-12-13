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
	}

	public Advice advise(GameData.SlayerTask task, Account a, String style, long budget, ToLongFunction<String> price)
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

		ad.monster = task.monsters.stream().filter(m -> m.combat != null).findFirst().orElse(task.monsters.isEmpty() ? null : task.monsters.get(0));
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
		}
		return ad;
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
			if (s.yours == null)
			{
				// nothing you own is on the Wiki's list for this slot: your best owned item for the style
				s.yours = bestOwned(slotName, family(ad.gear.style), a);
				s.yoursOffList = s.yours != null;
			}
			// Budget: the best-ranked option you own or can afford with what is left, slots taken
			// weapon first. Untradeable items you do not own cannot be bought, and money is never spent
			// on an item with less offence than the one you already have for the slot.
			s.budget = s.yours;
			for (int i = 0; i < Math.min(ownedRank, picks.size()); i++)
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
	}

	private Build build(String name, String fam, List<Slot> slots, int tier)
	{
		Build b = new Build();
		b.name = name;
		int stab = 0, slash = 0, crush = 0;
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
				b.speed = g.speed;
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
