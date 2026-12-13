package com.adventurelog.plan;

import com.adventurelog.data.GameData;
import com.adventurelog.data.Req;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

/**
 * Route planner over the requirement graph: a port of web/planner.js, kept in step with it.
 * Walks a goal's requirements, drops what the account already has, puts quests in order
 * (prerequisites first) and keeps the highest level needed per skill.
 */
public class Planner
{
	public static final List<String> SKILLS = Arrays.asList("Attack", "Strength", "Defence", "Ranged", "Prayer", "Magic",
		"Runecraft", "Construction", "Hitpoints", "Agility", "Herblore", "Thieving", "Crafting", "Fletching", "Slayer", "Hunter",
		"Mining", "Smithing", "Fishing", "Cooking", "Firemaking", "Woodcutting", "Farming", "Sailing");

	// Skills that cannot be trained at all before a quest (OSRS Wiki: Herblore, Runecraft). Same table as planner.js.
	private static final String[][] SKILL_UNLOCKS = {{"Herblore", "DRUIDIC_RITUAL", "3"}, {"Runecraft", "RUNE_MYSTERIES", "1"}};

	private final GameData data;

	public Planner(GameData data)
	{
		this.data = data;
	}

	public static int combatLevel(Account a)
	{
		double base = 0.25 * (a.level("Defence") + a.level("Hitpoints") + Math.floor(a.level("Prayer") / 2.0));
		double melee = 0.325 * (a.level("Attack") + a.level("Strength"));
		double range = 0.325 * Math.floor(1.5 * a.level("Ranged"));
		double mage = 0.325 * Math.floor(1.5 * a.level("Magic"));
		return (int) Math.floor(base + Math.max(melee, Math.max(range, mage)));
	}

	public int questPoints(Account a)
	{
		if (a.qp != null)
		{
			return a.qp;
		}
		int v = 0;
		for (String k : a.done)
		{
			GameData.Quest q = data.quests.get(k);
			if (q != null && !q.hidden)
			{
				v += q.qpReward;
			}
		}
		return v;
	}

	/** Everything a done quest needed must also be done. */
	public Set<String> impliedDone(Account a)
	{
		Set<String> done = new HashSet<>(a.done);
		List<String> stack = new ArrayList<>(done);
		while (!stack.isEmpty())
		{
			GameData.Quest q = data.quests.get(stack.remove(stack.size() - 1));
			if (q != null)
			{
				walkDone(q.requires, done, stack);
			}
		}
		for (Map.Entry<String, GameData.Quest> e : data.quests.entrySet())
		{
			List<String> v = e.getValue().variants;
			if (v != null && v.stream().anyMatch(done::contains))
			{
				done.add(e.getKey());
			}
		}
		return done;
	}

	private static void walkDone(List<Req> reqs, Set<String> done, List<String> stack)
	{
		for (Req r : reqs)
		{
			if ("quest".equals(r.type) && !r.startedIsEnough() && done.add(r.quest))
			{
				stack.add(r.quest);
			}
			if ("all".equals(r.type))
			{
				walkDone(r.of, done, stack);
			}
		}
	}

	/** Is one requirement already met? */
	public boolean has(Req r, Account a, Set<String> done)
	{
		switch (r.type == null ? "" : r.type)
		{
			case "quest":
				return done.contains(r.quest) || (r.startedIsEnough() && a.started.contains(r.quest));
			case "skill":
				return a.level(r.skill) >= r.level;
			case "skillsum":
				return r.skills.stream().mapToInt(a::level).sum() >= r.level;
			case "qp":
				return questPoints(a) >= r.amount;
			case "combat":
				return combatLevel(a) >= r.level;
			case "ironman":
				return a.ironman == r.is;
			case "kudos":
				return a.kudos != null && a.kudos >= r.amount;
			case "any":
				return r.of.stream().anyMatch(x -> has(x, a, done));
			case "all":
				return r.of.stream().allMatch(x -> has(x, a, done));
			default:
				return false;
		}
	}

	public Route plan(String goalName, List<Req> requires, String goalQuest, Account account, ToLongFunction<String> price)
	{
		return new Run(goalName, account, price).go(requires, goalQuest);
	}

	public Route planQuest(String key, Account a, ToLongFunction<String> price)
	{
		return plan(data.quests.get(key).name, Collections.emptyList(), key, a, price);
	}

	public Route planBoss(String name, Account a, ToLongFunction<String> price)
	{
		Req r = new Req();
		r.type = "boss";
		r.boss = name;
		return plan(name, Collections.singletonList(r), null, a, price);
	}

	public Route planItem(String name, Account a, ToLongFunction<String> price)
	{
		Req r = new Req();
		r.type = "obtain";
		r.item = name;
		r.qty = 1;
		List<Req> reqs = new ArrayList<>();
		reqs.add(r);
		// and what it takes to wear it, so a bought item is not shown as ready when you cannot use it
		for (String q : wearQuests(name))
		{
			if (data.quests.containsKey(q))
			{
				Req w = new Req();
				w.type = "quest";
				w.quest = q;
				reqs.add(w);
			}
		}
		Map<String, Integer> levels = data.wearReqs.get(name);
		if (levels != null)
		{
			levels.forEach((skill, level) -> {
				Req w = new Req();
				w.type = "skill";
				w.skill = skill;
				w.level = level;
				reqs.add(w);
			});
		}
		return plan(name, reqs, null, a, price);
	}

	/** Quests that must be done to wear an item (from the generated data, both sources merged). */
	public List<String> wearQuests(String item)
	{
		Set<String> out = new java.util.LinkedHashSet<>(data.wearQuests.getOrDefault(item, Collections.emptyList()));
		GameData.Bonuses g = data.gear.get(item);
		if (g != null)
		{
			out.addAll(g.quests);
		}
		return new ArrayList<>(out);
	}

	public String describe(Req r)
	{
		switch (r.type == null ? "" : r.type)
		{
			case "quest":
				GameData.Quest q = data.quests.get(r.quest);
				return (r.startedIsEnough() ? "Start " : "") + (q != null ? q.name : r.quest);
			case "skill":
				return r.level + " " + r.skill + (r.boostable ? " (boostable)" : "");
			case "skillsum":
				return r.level + " combined " + String.join(" + ", r.skills);
			case "qp":
				return r.amount + " quest points";
			case "combat":
				return "Combat level " + r.level;
			case "kudos":
				return r.amount + " Kudos";
			case "any":
				return r.text != null ? r.text : "One of: " + r.of.stream().filter(x -> !"ironman".equals(x.type))
					.map(this::describe).collect(Collectors.joining(" / "));
			case "all":
				return r.of.stream().map(this::describe).collect(Collectors.joining(" and "));
			case "ironman":
				return r.is ? "Ironman" : "Not an Ironman";
			case "boss":
				return "Kill " + r.boss;
			case "obtain":
				return "Get " + r.item;
			default:
				return r.text != null ? r.text : "?";
		}
	}

	private class Run
	{
		final String goal;
		final Account acc;
		final Set<String> done;
		final ToLongFunction<String> price;
		final Route out = new Route();
		final Map<String, Route.QuestStep> seen = new LinkedHashMap<>();
		final Map<String, Route.SkillNeed> skills = new LinkedHashMap<>();
		final Set<String> killSeen = new HashSet<>();
		final Set<String> itemSeen = new HashSet<>();
		int qpNeed;
		String qpWhy;
		int cbNeed;
		String cbWhy;

		Run(String goal, Account acc, ToLongFunction<String> price)
		{
			this.goal = goal;
			this.acc = acc;
			this.done = impliedDone(acc);
			this.price = price;
			out.goal = goal;
		}

		boolean has(Req r)
		{
			return Planner.this.has(r, acc, done);
		}

		int cost(Req r)
		{
			if (has(r))
			{
				return 0;
			}
			switch (r.type == null ? "" : r.type)
			{
				case "ironman":
					return 99;
				case "other":
				case "item":
					return 50;
				case "skill":
					return Math.max(0, r.level - acc.level(r.skill));
				case "quest":
					return 20;
				default:
					return 30;
			}
		}

		void needSkill(String s, int level, String why, boolean boostable)
		{
			Route.SkillNeed cur = skills.get(s);
			if (cur == null || level > cur.level)
			{
				cur = new Route.SkillNeed();
				cur.skill = s;
				cur.level = level;
				cur.boostable = boostable;
				cur.why.add(why);
				skills.put(s, cur);
			}
			else if (level == cur.level)
			{
				if (!cur.why.contains(why))
				{
					cur.why.add(why);
				}
				cur.boostable = cur.boostable && boostable;
			}
		}

		void other(String text, String why, boolean met, boolean blocking)
		{
			Route.Other o = new Route.Other();
			o.text = text;
			o.why = why;
			o.met = met;
			o.blocking = blocking;
			out.others.add(o);
		}

		void addReqs(List<Req> reqs, String why)
		{
			for (Req r : reqs)
			{
				switch (r.type == null ? "" : r.type)
				{
					case "quest":
						addQuest(r.quest, r.startedIsEnough());
						break;
					case "skill":
						needSkill(r.skill, r.level, why, r.boostable);
						break;
					case "skillsum":
						other(describe(r), why, has(r), true);
						break;
					case "qp":
						if (r.amount > qpNeed)
						{
							qpNeed = r.amount;
							qpWhy = why;
						}
						break;
					case "combat":
						if (r.soft)
						{
							other("Combat level " + r.level + " (Slayer masters can be asked to ignore this)", why, has(r), false);
						}
						else if (r.level > cbNeed)
						{
							cbNeed = r.level;
							cbWhy = why;
						}
						break;
					case "kudos":
						other(r.amount + " Kudos (Varrock Museum)", why, has(r), true);
						break;
					case "all":
						addReqs(r.of, why);
						break;
					case "any":
						if (!has(r))
						{
							out.choices.add(describe(r) + " (for " + why + ")");
							r.of.stream().min(Comparator.comparingInt(this::cost))
								.ifPresent(best -> addReqs(Collections.singletonList(best), why));
						}
						break;
					case "ironman":
						break;
					case "boss":
						addBoss(r.boss, why);
						break;
					case "obtain":
						obtain(r.item, why, Math.max(1, r.qty), 0);
						break;
					case "task":
						other(r.text, why, false, true);
						break;
					case "other":
					case "item":
						other(r.text, why, false, r.blocking == null || r.blocking);
						break;
					default:
						other("Unrecognised requirement in source data", why, false, true);
				}
			}
		}

		void addBoss(String name, String why)
		{
			if (!killSeen.add(name))
			{
				return;
			}
			GameData.Boss b = data.bosses.get(name);
			if (b == null)
			{
				other("Unknown boss " + name, why, false, true);
				return;
			}
			addReqs(b.requires, name);
			out.kills.add(name);
		}

		long unmet(String boss)
		{
			GameData.Boss b = data.bosses.get(boss);
			return b == null ? 99 : b.requires.stream().filter(x -> !has(x)).count();
		}

		// Materials that drop from a boss come from the boss; other tradeable materials are bought;
		// the goal itself and untradeable parts are made. Same rules as planner.js.
		void obtain(String name, String why, int qty, int depth)
		{
			if (depth > 4 || !itemSeen.add(name))
			{
				return;
			}
			GameData.Item it = data.items.get(name);
			boolean tradeable = price.applyAsLong(name) >= 0;
			boolean dropsFromBoss = it != null && !it.drops.isEmpty();
			Route.ItemStep step = new Route.ItemStep();
			step.item = name;
			step.qty = qty;
			step.why = why;
			if (depth > 0 && !dropsFromBoss && tradeable)
			{
				step.how = "buy";
			}
			else if (it != null && !it.recipes.isEmpty() && !(depth > 0 && dropsFromBoss))
			{
				GameData.Recipe r = it.recipes.get(0);
				for (GameData.Material m : r.materials)
				{
					obtain(m.item, name, m.qty, depth + 1);
				}
				for (Req s : r.skills)
				{
					needSkill(s.skill, s.level, name, s.boostable);
				}
				step.how = "make";
			}
			else if (dropsFromBoss)
			{
				String boss = it.drops.stream().min(Comparator.comparingLong(this::unmet)).orElse(null);
				addBoss(boss, name);
				step.how = "drop";
				step.from = boss;
			}
			else
			{
				step.how = tradeable ? "buy" : "obtain";
			}
			out.steps.add(step);
		}

		void addQuest(String key, boolean startOnly)
		{
			GameData.Quest q = data.quests.get(key);
			if (q == null)
			{
				other("Unknown quest " + key, goal, false, true);
				return;
			}
			Route.QuestStep e = seen.get(key);
			if (e != null)
			{
				e.startOnly = e.startOnly && startOnly;
				return;
			}
			e = new Route.QuestStep();
			e.key = key;
			e.name = q.name;
			e.done = done.contains(key);
			e.startOnly = startOnly;
			seen.put(key, e);
			if (!e.done)
			{
				addReqs(q.requires, q.name);
			}
			out.quests.add(e);
		}

		Route go(List<Req> requires, String goalQuest)
		{
			addReqs(requires, goal);
			if (goalQuest != null)
			{
				addQuest(goalQuest, false);
			}
			for (String[] u : SKILL_UNLOCKS)
			{
				Route.SkillNeed s = skills.get(u[0]);
				if (s != null && s.level > Integer.parseInt(u[2]) && !done.contains(u[1]) && data.quests.containsKey(u[1]) && !seen.containsKey(u[1]))
				{
					Route.QuestStep e = new Route.QuestStep();
					e.key = u[1];
					e.name = data.quests.get(u[1]).name;
					e.unlocks = u[0];
					seen.put(u[1], e);
					out.quests.add(0, e);
				}
			}
			for (Route.SkillNeed s : skills.values())
			{
				s.have = acc.level(s.skill);
			}
			out.skills.addAll(skills.values());
			out.skills.sort(Comparator.comparingInt(s -> SKILLS.indexOf(s.skill)));
			if (qpNeed > 0)
			{
				out.qp = new Route.Need();
				out.qp.need = qpNeed;
				out.qp.have = questPoints(acc);
				out.qp.estimated = acc.qp == null;
				out.qp.why = qpWhy;
			}
			if (cbNeed > 0)
			{
				out.combat = new Route.Need();
				out.combat.need = cbNeed;
				out.combat.have = combatLevel(acc);
				out.combat.why = cbWhy;
			}
			for (Route.QuestStep e : out.quests)
			{
				if (e.done)
				{
					continue;
				}
				for (Req r : data.quests.get(e.key).requires)
				{
					boolean depDone = "quest".equals(r.type) && seen.containsKey(r.quest) && seen.get(r.quest).done;
					if (!has(r) && !depDone)
					{
						e.missing.add(describe(r));
					}
				}
				e.ready = e.missing.isEmpty();
				if (out.next == null && e.ready)
				{
					out.next = e;
				}
			}
			return out;
		}
	}
}
