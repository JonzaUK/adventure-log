package com.adventurelog.plan;

import com.adventurelog.data.GameData;
import com.adventurelog.data.Req;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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

	private static double effort(GameData.Quest q)
	{
		switch (q.difficulty == null ? "" : q.difficulty)
		{
			case "Novice":
				return 1;
			case "Intermediate":
				return 2;
			case "Experienced":
				return 4;
			case "Master":
				return 8;
			case "Grandmaster":
				return 16;
			default:
				return 2;
		}
	}

	/**
	 * Quests not on the route whose fixed XP rewards cut the training the route still needs: on a fresh
	 * account Waterfall Quest's 13,750 Attack and Strength XP is quicker than training both to 30. Picked
	 * for the most training saved (as a share of each skill's remaining XP) for the least effort, until
	 * little is left to gain. Null when there's nothing to train.
	 */
	public Route.XpPlan planXpQuests(Route route, Account a, ToLongFunction<String> price, Route.QpPlan qp)
	{
		Map<String, Double> left = new LinkedHashMap<>(); // XP still to train, by skill
		Map<String, Double> need = new HashMap<>();
		for (Route.SkillNeed s : route.skills)
		{
			if (!s.met())
			{
				double x = xpForLevel(s.train) - startXp(a, s.skill);
				if (x > 0)
				{
					left.put(s.skill, x);
					need.put(s.skill, x);
				}
			}
		}
		if (left.isEmpty())
		{
			return null;
		}
		Set<String> done = impliedDone(a);
		Set<String> taken = new HashSet<>();
		route.quests.forEach(q -> taken.add(q.key));
		Set<String> inQp = new HashSet<>();
		if (qp != null)
		{
			qp.quests.forEach(q -> inQp.add(q.key));
		}
		Map<String, Route> routes = new LinkedHashMap<>();
		for (Map.Entry<String, GameData.Quest> e : data.quests.entrySet())
		{
			GameData.Quest q = e.getValue();
			if (q.hidden || done.contains(e.getKey()) || taken.contains(e.getKey()) || (Boolean.FALSE.equals(a.members) && q.members)
				|| q.xpReward.keySet().stream().noneMatch(left::containsKey))
			{
				continue;
			}
			Route r = planQuest(e.getKey(), a, price);
			// not a quest that leads through the goal, and nothing members-only for a free account
			if (r.quests.stream().anyMatch(s -> s.name.equals(route.goal) || route.goals.contains(s.name))
				|| (Boolean.FALSE.equals(a.members) && r.quests.stream().anyMatch(s -> data.quests.get(s.key).members)))
			{
				continue;
			}
			routes.put(e.getKey(), r);
		}
		Route.XpPlan plan = new Route.XpPlan();
		while (plan.quests.size() < 8)
		{
			String best = null;
			double bestScore = 0;
			for (Map.Entry<String, Route> e : routes.entrySet())
			{
				if (taken.contains(e.getKey()))
				{
					continue;
				}
				Route r = e.getValue();
				double saved = 0;
				double cost = 0;
				int fresh = 0;
				for (Route.QuestStep s : r.quests)
				{
					if (s.done || taken.contains(s.key))
					{
						continue;
					}
					fresh++;
					GameData.Quest q = data.quests.get(s.key);
					cost += effort(q);
					for (Map.Entry<String, Double> x : q.xpReward.entrySet())
					{
						Double l = left.get(x.getKey());
						// XP in a skill the chain needs above the level you're training to anyway saves nothing
						int target = route.skills.stream().filter(m -> m.skill.equals(x.getKey())).mapToInt(m -> m.train).findFirst().orElse(0);
						boolean needsIt = r.skills.stream().anyMatch(n -> n.skill.equals(x.getKey()) && !n.met() && n.train > target);
						if (l != null && l > 0 && !needsIt)
						{
							saved += Math.min(l, x.getValue()) / need.get(x.getKey());
						}
					}
				}
				if (fresh > 4)
				{
					continue; // a long chain of quests is not a shortcut
				}
				if (route.skillGoal != null)
				{
					// a skill goal is a long grind, so compare time: the training the XP saves against the quests
					// and any levels they need
					double savedHours = 0;
					double questTime = 0;
					for (Route.QuestStep s : r.quests)
					{
						if (s.done || taken.contains(s.key))
						{
							continue;
						}
						GameData.Quest q = data.quests.get(s.key);
						questTime += questHours(q);
						Double x = q.xpReward.get(route.skillGoal);
						Double l = left.get(route.skillGoal);
						if (x != null && l != null && l > 0)
						{
							double from = xpForLevel(route.skills.get(0).train) - l;
							Double h = trainingHours(route.skillGoal, from, from + Math.min(x, l), a.ironman);
							savedHours += h != null ? h : 0;
						}
					}
					for (Route.SkillNeed s : r.skills)
					{
						if (!s.met() && !s.skill.equals(route.skillGoal))
						{
							Double h = trainingHours(s.skill, startXp(a, s.skill), xpForLevel(s.train), a.ironman);
							questTime += h != null ? h : 1;
						}
					}
					double score = savedHours / Math.max(questTime, 0.25);
					if (savedHours > 0 && score >= 1 && score > bestScore)
					{
						best = e.getKey();
						bestScore = score;
					}
					continue;
				}
				for (Route.SkillNeed s : r.skills)
				{
					// training it would need beyond what the route needs anyway
					Route.SkillNeed mine = route.skills.stream().filter(m -> m.skill.equals(s.skill)).findFirst().orElse(null);
					int already = mine != null ? Math.max(mine.train, s.have) : s.have;
					cost += Math.max(0, s.train - already);
				}
				if (r.qp != null && !r.qp.met() && (qp == null || qp.base + qp.gain < r.qp.need))
				{
					cost += 10;
				}
				double score = saved / Math.max(cost, 0.5);
				if (saved >= 0.05 && score >= 0.04 && score > bestScore)
				{
					best = e.getKey();
					bestScore = score;
				}
			}
			if (best == null)
			{
				break;
			}
			Route.XpQuest xq = new Route.XpQuest();
			Route chosen = routes.get(best);
			for (Route.QuestStep s : chosen.quests)
			{
				if (!s.done && taken.add(s.key))
				{
					xq.chain.add(s);
					for (Map.Entry<String, Double> x : data.quests.get(s.key).xpReward.entrySet())
					{
						int target = route.skills.stream().filter(m -> m.skill.equals(x.getKey())).mapToInt(m -> m.train).findFirst().orElse(0);
						boolean needsIt = chosen.skills.stream().anyMatch(n -> n.skill.equals(x.getKey()) && !n.met() && n.train > target);
						if (left.containsKey(x.getKey()) && !needsIt)
						{
							xq.gives.merge(x.getKey(), x.getValue(), Double::sum);
							left.merge(x.getKey(), -x.getValue(), Double::sum);
						}
					}
				}
			}
			taken.add(best);
			xq.alsoForQp = inQp.contains(best);
			plan.quests.add(xq);
		}
		if (plan.quests.isEmpty())
		{
			return null;
		}
		for (Route.SkillNeed s : route.skills)
		{
			Double l = left.get(s.skill);
			if (l != null)
			{
				// the level whose XP, plus these rewards, still meets the requirement
				double target = xpForLevel(s.train) - (need.get(s.skill) - Math.max(0, l));
				int lvl = levelForXp(target);
				if (xpForLevel(lvl) < target)
				{
					lvl++;
				}
				plan.trainAfter.put(s.skill, Math.max(s.have, Math.min(lvl, s.train)));
			}
		}
		return plan;
	}

	/** The account as the journey goes: XP per skill, quests done or started, quest points. */
	private static class Sim
	{
		final Map<String, Double> xp = new HashMap<>();
		final Set<String> done = new HashSet<>();
		final Set<String> started = new HashSet<>();
		int qp;
		int combatFloor;
		/** Use boosts for boostable skill requirements (a setting). */
		boolean useBoosts;
		/** Boosts the requirements last checked by gaps() lean on: skill -> level needed. */
		Map<String, Integer> boosted = new HashMap<>();

		int level(String skill)
		{
			return levelForXp(xp.get(skill));
		}

		int combat()
		{
			Account a = new Account();
			for (String s : SKILLS)
			{
				a.levels.put(s, level(s));
			}
			return Math.max(combatFloor, combatLevel(a));
		}
	}

	/** Gaps a set of requirements leaves: skill -> level (Combat for combat level); false when blocked outright. */
	private boolean gaps(List<Req> reqs, Sim sim, Map<String, Integer> gaps, Set<String> boost)
	{
		for (Req r : reqs)
		{
			switch (r.type == null ? "" : r.type)
			{
				case "quest":
					if (!sim.done.contains(r.quest) && !(r.startedIsEnough() && sim.started.contains(r.quest)))
					{
						return false;
					}
					break;
				case "skill":
					if (sim.level(r.skill) < r.level && r.boostable && sim.useBoosts && boostTo(r.skill, r.level) < r.level)
					{
						// train (if needed) to where a boost you can buy covers the rest
						int floor = boostTo(r.skill, r.level);
						sim.boosted.merge(r.skill, r.level, Math::max);
						if (sim.level(r.skill) < floor)
						{
							gaps.merge(r.skill, floor, Math::max);
							boost.add(r.skill);
						}
					}
					else if (sim.level(r.skill) < r.level)
					{
						gaps.merge(r.skill, r.level, Math::max);
						if (r.boostable)
						{
							boost.add(r.skill);
						}
					}
					break;
				case "qp":
					if (sim.qp < r.amount)
					{
						return false;
					}
					break;
				case "combat":
					if (!r.soft && sim.combat() < r.level)
					{
						gaps.merge("Combat", r.level, Math::max);
					}
					break;
				case "all":
					if (!gaps(r.of, sim, gaps, boost))
					{
						return false;
					}
					break;
				case "any":
				{
					Map<String, Integer> best = null;
					double bestCost = 0;
					Map<String, Integer> outer = sim.boosted;
					Map<String, Integer> bestBoosted = null;
					for (Req o : r.of)
					{
						Map<String, Integer> g = new HashMap<>();
						sim.boosted = new HashMap<>();
						if (gaps(Collections.singletonList(o), sim, g, new HashSet<>()))
						{
							double c = trainCost(g, sim);
							if (best == null || c < bestCost)
							{
								best = g;
								bestCost = c;
								bestBoosted = sim.boosted;
							}
						}
					}
					sim.boosted = outer;
					if (best == null)
					{
						return false;
					}
					best.forEach((k, v) -> gaps.merge(k, v, Math::max));
					bestBoosted.forEach((k, v) -> outer.merge(k, v, Math::max));
					break;
				}
				default:
					break; // kudos, items and the like are listed separately, not ordered
			}
		}
		return true;
	}

	/**
	 * The lowest level from which a boost you can buy reaches level, or level itself when no boost helps.
	 * Boosts that grow with your level are worked out at the level you'd drink them at.
	 */
	int boostTo(String skill, int level)
	{
		List<GameData.Boost> list = data.boosts.get(skill);
		if (list == null || list.isEmpty())
		{
			return level;
		}
		int lowest = level;
		for (GameData.Boost b : list)
		{
			for (int from = level - 1; from >= 1 && from + b.at(from) >= level; from--)
			{
				lowest = Math.min(lowest, from);
			}
		}
		return lowest;
	}

	/** The weakest boost you can buy that takes skill from have to need, or null. */
	public GameData.Boost boostFor(String skill, int have, int need)
	{
		GameData.Boost pick = null;
		for (GameData.Boost b : data.boosts.getOrDefault(skill, Collections.emptyList()))
		{
			if (have + b.at(have) >= need && (pick == null || b.at(have) < pick.at(have)))
			{
				pick = b;
			}
		}
		return pick;
	}

	private static double trainCost(Map<String, Integer> gaps, Sim sim)
	{
		double c = 0;
		for (Map.Entry<String, Integer> g : gaps.entrySet())
		{
			c += "Combat".equals(g.getKey()) ? 60000.0 * (g.getValue() - sim.combat())
				: Math.max(0, xpForLevel(g.getValue()) - sim.xp.get(g.getKey()));
		}
		return c;
	}

	/**
	 * The way to the goal, step by step. Quests are done as soon as they can be, so their XP comes before
	 * any training; only when no quest left can be done without more levels does a training step appear,
	 * for the quest that needs the least training, and only up to the level it needs. Quests for quest
	 * points and quests whose XP saves training are fitted in the same way.
	 */
	public Route.Journey planJourney(Route route, Account a, Route.QpPlan qp, Route.XpPlan xpPlan)
	{
		Route.Journey j = new Route.Journey();
		Sim sim = new Sim();
		for (String s : SKILLS)
		{
			sim.xp.put(s, startXp(a, s));
		}
		sim.done.addAll(impliedDone(a));
		sim.started.addAll(a.started);
		sim.qp = questPoints(a);
		sim.useBoosts = a.boosts;

		// the quests to fit in, in order of preference when several can be done
		Map<String, Route.QuestStep> pool = new LinkedHashMap<>();
		Map<String, String> reason = new HashMap<>();
		for (Route.QuestStep q : route.quests)
		{
			if (!q.done)
			{
				pool.put(q.key, q);
				reason.put(q.key, "route");
			}
		}
		if (xpPlan != null)
		{
			for (Route.XpQuest xq : xpPlan.quests)
			{
				for (Route.QuestStep q : xq.chain)
				{
					pool.putIfAbsent(q.key, q);
					reason.putIfAbsent(q.key, "xp");
				}
			}
		}
		if (qp != null)
		{
			for (Route.QuestStep q : qp.quests)
			{
				pool.putIfAbsent(q.key, q);
				reason.putIfAbsent(q.key, "qp");
			}
		}

		// the most each skill is needed at for the goal itself; a quest picked only for its XP is dropped
		// if it would need training beyond that
		Map<String, Integer> top = new HashMap<>();
		route.skills.forEach(n -> top.put(n.skill, n.level));
		int topCombat = route.combat != null ? route.combat.need : 0;

		while (!pool.isEmpty())
		{
			String pick = null;
			Map<String, Integer> pickGaps = null;
			Set<String> pickBoost = null;
			Map<String, Integer> pickBoosted = null;
			double pickCost = 0;
			for (Map.Entry<String, Route.QuestStep> e : pool.entrySet())
			{
				GameData.Quest q = data.quests.get(e.getKey());
				Map<String, Integer> g = new LinkedHashMap<>();
				Set<String> boost = new HashSet<>();
				sim.boosted = new HashMap<>();
				if (!gaps(q.requires, sim, g, boost))
				{
					continue;
				}
				if ("xp".equals(reason.get(e.getKey())) && g.entrySet().stream().anyMatch(x -> "Combat".equals(x.getKey())
					? x.getValue() > topCombat : x.getValue() > top.getOrDefault(x.getKey(), 0)))
				{
					continue;
				}
				double c = trainCost(g, sim);
				if (pick == null || c < pickCost)
				{
					pick = e.getKey();
					pickGaps = g;
					pickBoost = boost;
					pickBoosted = sim.boosted;
					pickCost = c;
				}
				if (c == 0)
				{
					break; // the first quest that can be done now
				}
			}
			if (pick == null)
			{
				for (Map.Entry<String, Route.QuestStep> e : pool.entrySet())
				{
					if (!"xp".equals(reason.get(e.getKey())))
					{
						j.stuck.add(e.getValue().name);
					}
				}
				break;
			}
			Route.QuestStep q = pool.remove(pick);
			GameData.Quest gq = data.quests.get(pick);
			if (!pickGaps.isEmpty())
			{
				Integer cb = pickGaps.remove("Combat");
				if (!pickGaps.isEmpty())
				{
					j.steps.add(train(pickGaps, sim, q.name, pickBoost));
				}
				if (cb != null && sim.combat() < cb)
				{
					j.steps.add(combatStep(sim, cb, q.name, top));
				}
			}
			Route.Step s = new Route.Step();
			s.quest = q;
			s.reason = reason.get(pick);
			for (Map.Entry<String, Integer> b : pickBoosted.entrySet())
			{
				int have = sim.level(b.getKey());
				GameData.Boost item = have < b.getValue() ? boostFor(b.getKey(), have, b.getValue()) : null;
				if (item != null)
				{
					s.boosts.add(new Route.Boost(b.getKey(), have, b.getValue(), item.item));
				}
			}
			if (q.startOnly)
			{
				s.kind = "start";
				sim.started.add(pick);
			}
			else
			{
				s.kind = "quest";
				sim.done.add(pick);
				s.qpGain = gq.qpReward;
				sim.qp += gq.qpReward;
				Map<String, Integer> before = new HashMap<>();
				SKILLS.forEach(sk -> before.put(sk, sim.level(sk)));
				for (Map.Entry<String, Double> x : gq.xpReward.entrySet())
				{
					if (sim.xp.containsKey(x.getKey()))
					{
						sim.xp.merge(x.getKey(), x.getValue(), Double::sum);
						s.xp.put(x.getKey(), x.getValue());
					}
				}
				spendLamps(gq, a, sim, top, s);
				for (String sk : SKILLS)
				{
					int after = sim.level(sk);
					if (after > before.get(sk))
					{
						s.levels.put(sk, new int[]{before.get(sk), after});
						j.fromQuests.merge(sk, after - before.get(sk), Integer::sum);
					}
				}
			}
			s.qpAfter = sim.qp;
			if ("quest".equals(s.kind))
			{
				s.completes = route.goalQuests.get(pick);
			}
			j.steps.add(s);
		}

		// the goal's own requirements (a boss, an item): what's left after every quest
		Map<String, Integer> last = new LinkedHashMap<>();
		Set<String> boost = new HashSet<>();
		Set<String> lastWhy = new java.util.LinkedHashSet<>();
		Map<String, Integer> finalBoosts = new LinkedHashMap<>();
		for (Route.SkillNeed n : route.skills)
		{
			// a boostable need the quests already planned a boost for (or that one can cover) needs no more training
			int need = n.boostable && sim.useBoosts ? boostTo(n.skill, n.level) : n.level;
			if (need < n.level && sim.level(n.skill) < n.level)
			{
				finalBoosts.put(n.skill, n.level);
			}
			if (sim.level(n.skill) < need)
			{
				last.put(n.skill, need);
				lastWhy.addAll(n.why);
				if (n.boostable)
				{
					boost.add(n.skill);
				}
			}
		}
		if (!last.isEmpty())
		{
			// with several goals, name the ones this training is for rather than "My goals"
			String what = route.goals.size() > 1 && !lastWhy.isEmpty() ? String.join(", ", lastWhy) : route.goal;
			Route.Step t = train(last, sim, what, boost);
			t.kind = "final";
			j.steps.add(t);
		}
		// boosts for the goal's own boostable needs go on the step just before it
		for (Map.Entry<String, Integer> b : finalBoosts.entrySet())
		{
			int have = sim.level(b.getKey());
			GameData.Boost item = have < b.getValue() ? boostFor(b.getKey(), have, b.getValue()) : null;
			if (item != null && !j.steps.isEmpty())
			{
				j.steps.get(j.steps.size() - 1).boosts.add(new Route.Boost(b.getKey(), have, b.getValue(), item.item));
			}
		}
		if (route.combat != null && sim.combat() < route.combat.need)
		{
			j.steps.add(combatStep(sim, route.combat.need, route.combat.why, top));
		}
		// then the bosses and items: kills that aren't just for a drop, then each item, materials first
		for (String boss : route.kills)
		{
			if (route.steps.stream().anyMatch(i -> "drop".equals(i.how) && boss.equals(i.from)))
			{
				continue;
			}
			Route.Step k = new Route.Step();
			k.kind = "kill";
			k.boss = boss;
			k.forWhat = route.goal;
			if (boss.equals(route.goal) || route.goals.contains(boss))
			{
				k.completes = boss;
			}
			j.steps.add(k);
		}
		for (Route.ItemStep it : route.steps)
		{
			if (a.owns(it.item))
			{
				continue;
			}
			Route.Step s = new Route.Step();
			s.kind = "item";
			s.item = it;
			s.forWhat = it.why;
			if (it.item.equals(route.goal) || route.goals.contains(it.item))
			{
				s.completes = it.item;
			}
			j.steps.add(s);
		}
		if (route.cape != null)
		{
			for (int i = j.steps.size() - 1; i >= 0; i--)
			{
				if (j.steps.get(i).quest != null)
				{
					j.steps.get(i).completes = route.cape;
					break;
				}
			}
		}
		for (String sk : SKILLS)
		{
			int sum = 0;
			for (Route.Step s : j.steps)
			{
				if (s.quest == null && s.levels.containsKey(sk))
				{
					sum += s.levels.get(sk)[1] - s.levels.get(sk)[0];
				}
			}
			if (sum > 0)
			{
				j.trained.put(sk, sum);
			}
		}
		estimateHours(j, a);
		return j;
	}

	private static final List<List<String>> COMBAT_STYLES = Arrays.asList(
		Arrays.asList("Attack", "Strength", "Defence", "Prayer"),
		Arrays.asList("Ranged", "Defence", "Prayer"),
		Arrays.asList("Magic", "Defence", "Prayer"));

	/** Combat level before rounding down, so a single level's worth of progress shows. */
	private static double combatExact(Map<String, Double> xp)
	{
		return combatExact(xp, -1);
	}

	/** With style 0, 1 or 2 only that style's term counts (melee, ranged, magic); -1 takes the highest, as the game does. */
	private static double combatExact(Map<String, Double> xp, int style)
	{
		java.util.function.ToIntFunction<String> l = s -> levelForXp(xp.get(s));
		double base = 0.25 * (l.applyAsInt("Defence") + l.applyAsInt("Hitpoints") + Math.floor(l.applyAsInt("Prayer") / 2.0));
		double melee = 0.325 * (l.applyAsInt("Attack") + l.applyAsInt("Strength"));
		double range = 0.325 * Math.floor(1.5 * l.applyAsInt("Ranged"));
		double mage = 0.325 * Math.floor(1.5 * l.applyAsInt("Magic"));
		return base + (style == 0 ? melee : style == 1 ? range : style == 2 ? mage : Math.max(melee, Math.max(range, mage)));
	}

	/**
	 * Which combat skills to train to reach a combat level, for the least XP: tried for melee, ranged and
	 * magic, one level at a time where it raises combat the most per XP. Levels the goal needs later anyway
	 * cost next to nothing, and training a combat skill also gives Hitpoints a third as much XP.
	 */
	private Route.Step combatStep(Sim sim, int need, String forWhat, Map<String, Integer> top)
	{
		Map<String, Double> best = null;
		double bestCost = 0;
		for (int si = 0; si < COMBAT_STYLES.size(); si++)
		{
			List<String> style = COMBAT_STYLES.get(si);
			Map<String, Double> xp = new HashMap<>(sim.xp);
			double cost = 0;
			for (int guard = 0; guard < 400 && (int) Math.floor(combatExact(xp)) < need; guard++)
			{
				String pick = null;
				double pickRatio = 0;
				double pickCost = 0;
				Map<String, Double> pickXp = null;
				for (String sk : style)
				{
					int lvl = levelForXp(xp.get(sk));
					if (lvl >= 99)
					{
						continue;
					}
					double add = xpForLevel(lvl + 1) - xp.get(sk);
					Map<String, Double> after = new HashMap<>(xp);
					after.put(sk, xp.get(sk) + add);
					if (!"Prayer".equals(sk))
					{
						after.merge("Hitpoints", add / 3, Double::sum);
					}
					double gain = combatExact(after, si) - combatExact(xp, si);
					double c = lvl + 1 <= top.getOrDefault(sk, 0) ? add * 0.05 : add;
					double ratio = gain / Math.max(c, 1);
					if (gain > 0 && (pick == null || ratio > pickRatio))
					{
						pick = sk;
						pickRatio = ratio;
						pickCost = c;
						pickXp = after;
					}
				}
				if (pick == null)
				{
					break;
				}
				xp = pickXp;
				cost += pickCost;
			}
			if ((int) Math.floor(combatExact(xp)) >= need && (best == null || cost < bestCost))
			{
				best = xp;
				bestCost = cost;
			}
		}
		Route.Step t = new Route.Step();
		t.kind = "combat";
		t.need = need;
		t.have = sim.combat();
		t.forWhat = forWhat;
		if (best == null)
		{
			sim.combatFloor = need;
			return t;
		}
		for (String sk : SKILLS)
		{
			int from = sim.level(sk);
			int to = levelForXp(best.get(sk));
			if (to > from)
			{
				t.levels.put(sk, new int[]{from, to});
			}
		}
		sim.xp.putAll(best);
		return t;
	}

	/**
	 * Spend a quest's lamps: in the account's chosen skill when the lamp allows it, otherwise (or on "auto")
	 * in the allowed skill with the most XP still to go before the goal's requirement. A lamp no skill on
	 * the route needs is kept for later. Nothing is spent when the setting is "none".
	 */
	private void spendLamps(GameData.Quest gq, Account a, Sim sim, Map<String, Integer> top, Route.Step s)
	{
		if ("none".equals(a.lamps))
		{
			return;
		}
		for (GameData.Lamp lp : gq.lamps)
		{
			for (int n = 0; n < lp.count; n++)
			{
				String pick = null;
				if (!"auto".equals(a.lamps) && lp.allows(a.lamps) && sim.level(a.lamps) >= lp.minLevel)
				{
					pick = a.lamps;
				}
				else
				{
					double most = 0;
					for (String sk : SKILLS)
					{
						if (!lp.allows(sk) || sim.level(sk) < lp.minLevel || !top.containsKey(sk))
						{
							continue;
						}
						double left = xpForLevel(top.get(sk)) - sim.xp.get(sk);
						if (left > most)
						{
							most = left;
							pick = sk;
						}
					}
				}
				if (pick == null)
				{
					s.lampsKept++;
					continue;
				}
				sim.xp.merge(pick, lp.xp, Double::sum);
				s.lamps.merge(pick, lp.xp, Double::sum);
			}
		}
	}

	private Route.Step train(Map<String, Integer> gaps, Sim sim, String forWhat, Set<String> boost)
	{
		Route.Step t = new Route.Step();
		t.kind = "train";
		t.forWhat = forWhat;
		List<String> order = new ArrayList<>(gaps.keySet());
		order.sort(Comparator.comparingInt(SKILLS::indexOf));
		for (String sk : order)
		{
			int to = gaps.get(sk);
			int from = sim.level(sk);
			if (to > from)
			{
				t.levels.put(sk, new int[]{from, to});
				sim.xp.put(sk, (double) xpForLevel(to));
				t.boostable |= boost.contains(sk);
			}
		}
		return t;
	}

	/**
	 * When a route needs more quest points than you have, pick quests to earn them: the ones that give the
	 * most quest points for the least effort (difficulty, levels to train, prerequisite quests), together
	 * with their prerequisites. Members quests are left out for a free-to-play account. Null when the
	 * route's quest points are already met.
	 */
	public Route.QpPlan planQuestPoints(Route route, Account a, ToLongFunction<String> price)
	{
		if (route.qp == null || route.qp.met())
		{
			return null;
		}
		Set<String> done = impliedDone(a);
		Set<String> onRoute = new HashSet<>();
		Set<String> blocked = new HashSet<>(); // quests that need the quest points themselves, and what follows them
		for (Route.QuestStep q : route.quests)
		{
			onRoute.add(q.key);
		}
		for (Map.Entry<String, GameData.Quest> e : data.quests.entrySet())
		{
			if (e.getValue().name.equals(route.qp.why))
			{
				blocked.add(e.getKey());
			}
		}
		Route.QpPlan plan = new Route.QpPlan();
		plan.need = route.qp.need;
		plan.base = route.qp.have;
		boolean after = false;
		for (Route.QuestStep q : route.quests)
		{
			after |= blocked.contains(q.key);
			if (after)
			{
				blocked.add(q.key);
			}
			else if (!q.done)
			{
				plan.base += data.quests.get(q.key).qpReward;
			}
		}
		if (plan.enough())
		{
			return plan;
		}

		// each candidate's own route, worked out once
		Map<String, Route> routes = new LinkedHashMap<>();
		for (Map.Entry<String, GameData.Quest> e : data.quests.entrySet())
		{
			GameData.Quest q = e.getValue();
			if (q.hidden || q.qpReward <= 0 || "diary".equals(q.kind) || done.contains(e.getKey()) || onRoute.contains(e.getKey())
				|| (Boolean.FALSE.equals(a.members) && q.members))
			{
				continue;
			}
			Route r = planQuest(e.getKey(), a, price);
			if (r.quests.stream().anyMatch(s -> blocked.contains(s.key))
				|| (Boolean.FALSE.equals(a.members) && r.quests.stream().anyMatch(s -> data.quests.get(s.key).members)))
			{
				continue;
			}
			routes.put(e.getKey(), r);
		}

		Set<String> picked = new LinkedHashSet<>();
		Map<String, Route.SkillNeed> skills = new LinkedHashMap<>();
		while (!plan.enough())
		{
			String best = null;
			double bestScore = 0;
			for (Map.Entry<String, Route> e : routes.entrySet())
			{
				if (picked.contains(e.getKey()))
				{
					continue;
				}
				Route r = e.getValue();
				// its own quest-point need must be reachable with what is planned so far
				if (r.qp != null && r.qp.need > plan.base + plan.gain)
				{
					continue;
				}
				int gain = 0;
				double cost = 0;
				for (Route.QuestStep s : r.quests)
				{
					if (!s.done && !picked.contains(s.key) && !onRoute.contains(s.key))
					{
						GameData.Quest q = data.quests.get(s.key);
						gain += q.qpReward;
						cost += effort(q);
					}
				}
				for (Route.SkillNeed s : r.skills)
				{
					Route.SkillNeed have = skills.get(s.skill);
					int from = Math.max(s.have, have != null ? have.level : 0);
					cost += Math.max(0, s.train - from) / 2.0;
				}
				if (r.combat != null && !r.combat.met())
				{
					cost += (r.combat.need - r.combat.have) / 2.0;
				}
				if (gain <= 0)
				{
					continue;
				}
				// quest points per unit of effort; a small push towards just enough rather than overshooting
				double score = gain / cost - (plan.base + plan.gain + gain > plan.need + 5 ? 0.05 : 0);
				if (best == null || score > bestScore)
				{
					best = e.getKey();
					bestScore = score;
				}
			}
			if (best == null)
			{
				break; // nothing reachable left
			}
			Route r = routes.get(best);
			for (Route.QuestStep s : r.quests)
			{
				if (!s.done && !onRoute.contains(s.key) && picked.add(s.key))
				{
					plan.quests.add(s);
					plan.gain += data.quests.get(s.key).qpReward;
				}
			}
			for (Route.SkillNeed s : r.skills)
			{
				Route.SkillNeed cur = skills.get(s.skill);
				if (!s.met() && (cur == null || s.train > cur.train))
				{
					skills.put(s.skill, s);
				}
			}
		}
		plan.skills.addAll(skills.values());
		plan.skills.sort(Comparator.comparingInt(s -> SKILLS.indexOf(s.skill)));
		return plan;
	}

	private static final int[] XP_TABLE = new int[127];

	static
	{
		double points = 0;
		for (int lvl = 1; lvl < XP_TABLE.length; lvl++)
		{
			XP_TABLE[lvl] = (int) Math.floor(points / 4);
			points += Math.floor(lvl + 300 * Math.pow(2, lvl / 7.0));
		}
	}

	/** Experience at the start of a level (the game's table). */
	/**
	 * Hours to train a skill from one XP to another at Wise Old Man's efficient rates (the fastest known methods),
	 * or null when there's no rate for it (e.g. skills that efficient players get as a by-product).
	 */
	public Double trainingHours(String skill, double fromXp, double toXp, boolean ironman)
	{
		Map<String, List<GameData.Rate>> rates = data.trainingRates.get(ironman ? "ironman" : "main");
		List<GameData.Rate> rs = rates == null ? null : rates.get(skill);
		if (rs == null || rs.isEmpty())
		{
			return null;
		}
		double hours = 0;
		for (int i = 0; i < rs.size(); i++)
		{
			double lo = Math.max(fromXp, rs.get(i).startExp);
			double hi = Math.min(toXp, i + 1 < rs.size() ? rs.get(i + 1).startExp : Double.MAX_VALUE);
			if (hi > lo)
			{
				if (rs.get(i).rate <= 0)
				{
					return null;
				}
				hours += (hi - lo) / rs.get(i).rate;
			}
		}
		return hours;
	}

	/** The method behind a skill's rate at a given XP ("Hallowed Sepulchre"), or null. */
	public String trainingMethod(String skill, double xp, boolean ironman)
	{
		Map<String, List<GameData.Rate>> rates = data.trainingRates.get(ironman ? "ironman" : "main");
		List<GameData.Rate> rs = rates == null ? null : rates.get(skill);
		String m = null;
		if (rs != null)
		{
			for (GameData.Rate r : rs)
			{
				if (r.startExp <= xp)
				{
					m = r.method;
				}
			}
		}
		return m;
	}

	private void estimateHours(Route.Journey j, Account a)
	{
		for (Route.Step s : j.steps)
		{
			if (s.quest != null || s.boss != null || s.item != null || s.levels.isEmpty())
			{
				continue;
			}
			double h = 0;
			boolean all = true;
			for (Map.Entry<String, int[]> e : s.levels.entrySet())
			{
				if ("Hitpoints".equals(e.getKey()))
				{
					continue; // comes with combat training
				}
				int from = e.getValue()[0];
				double fromXp = a.xp.containsKey(e.getKey()) && a.level(e.getKey()) == from ? a.xp.get(e.getKey()) : xpForLevel(from);
				Double x = trainingHours(e.getKey(), fromXp, xpForLevel(e.getValue()[1]), a.ironman);
				if (x == null)
				{
					all = false;
					j.noRate.add(e.getKey());
				}
				else
				{
					h += x;
				}
			}
			s.hours = all ? h : null;
			j.trainHours += h;
		}
	}

	public static int xpForLevel(int level)
	{
		return XP_TABLE[Math.max(1, Math.min(99, level))];
	}

	public static int levelForXp(double xp)
	{
		int lvl = 1;
		while (lvl < 99 && XP_TABLE[lvl + 1] <= xp)
		{
			lvl++;
		}
		return lvl;
	}

	private static double startXp(Account a, String skill)
	{
		Integer x = a.xp.get(skill);
		return x != null ? x : xpForLevel(a.level(skill));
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

	/** A goal by kind (quest, diary, miniquest, boss, item) and key, as the goal lists hold them. */
	public Route planGoal(String kind, String key, Account a, ToLongFunction<String> price)
	{
		switch (kind)
		{
			case "boss":
				return planBoss(key, a, price);
			case "item":
				return planItem(key, a, price);
			case "cape":
				return planCape(key, a, price);
			case "ca":
				return planCa(key, a, price);
			case "skill":
				return planSkill(key, a, price);
			default:
				return planQuest(key, a, price);
		}
	}

	/** A skill goal's key: "Fishing:99". */
	public static String skillKey(String skill, int level)
	{
		return skill + ":" + level;
	}

	/** "99 Fishing" for the key "Fishing:99". */
	public static String skillGoalName(String key)
	{
		String[] p = key.split(":");
		return p[1] + " " + p[0];
	}

	/** Reads "70 agility", "agility 70" or "99 fishing" as a skill goal key, or null. */
	public static String parseSkillGoal(String text)
	{
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*(?:(\\d{1,2})\\s+([a-z]+)|([a-z]+)\\s+(\\d{1,2}))\\s*$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(text);
		if (!m.matches())
		{
			return null;
		}
		int level = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(4));
		String word = (m.group(2) != null ? m.group(2) : m.group(3)).toLowerCase(Locale.ROOT);
		if (level < 2 || level > 99)
		{
			return null;
		}
		for (String s : SKILLS)
		{
			if (s.toLowerCase(Locale.ROOT).equals(word) || "runecrafting".equals(word) && "Runecraft".equals(s))
			{
				return skillKey(s, level);
			}
		}
		return null;
	}

	private static List<Req> skillReqs(String key)
	{
		String[] p = key.split(":");
		Req r = new Req();
		r.type = "skill";
		r.skill = p[0];
		r.level = Integer.parseInt(p[1]);
		return Collections.singletonList(r);
	}

	/**
	 * A skill level goal: quests whose XP gets you part of the way first (and any quest the skill needs to
	 * be trained at all, like Druidic Ritual for Herblore), then the training left, with an hours estimate.
	 */
	public Route planSkill(String key, Account a, ToLongFunction<String> price)
	{
		Route r = plan(skillGoalName(key), skillReqs(key), null, a, price);
		r.skillGoal = key.split(":")[0];
		return r;
	}

	/**
	 * Rough hours a quest takes, from the Wiki's length. A planning estimate (the Wiki gives no times), used
	 * only to compare a quest with the training its XP saves.
	 */
	static double questHours(GameData.Quest q)
	{
		switch (q.length == null ? "" : q.length)
		{
			case "Very Short":
				return 0.25;
			case "Short":
				return 0.5;
			case "Medium":
				return 1;
			case "Long":
				return 2;
			case "Very Long":
				return 4;
			default:
				return effort(q) / 2;
		}
	}

	/** The big goals: key -> name. */
	public static final Map<String, String> CAPES = new LinkedHashMap<>();
	static
	{
		CAPES.put("QUEST_CAPE", "Quest point cape");
		CAPES.put("DIARY_CAPE", "Achievement diary cape");
	}

	/** What a cape needs: every quest (quest cape) or every diary (diary cape). */
	public List<String> capeParts(String key)
	{
		String kind = "DIARY_CAPE".equals(key) ? "diary" : "quest";
		List<String> out = new ArrayList<>();
		for (Map.Entry<String, GameData.Quest> e : data.quests.entrySet())
		{
			if (kind.equals(e.getValue().kind) && !e.getValue().hidden)
			{
				out.add(e.getKey());
			}
		}
		return out;
	}

	/** A cape planned as one route: every quest (or diary) still to do, in order. */
	public Route planCape(String key, Account a, ToLongFunction<String> price)
	{
		String name = CAPES.getOrDefault(key, key);
		List<String> parts = capeParts(key);
		Set<String> done = impliedDone(a);
		List<String[]> goals = new ArrayList<>();
		for (String p : parts)
		{
			if (!done.contains(p))
			{
				goals.add(new String[]{"quest", p});
			}
		}
		Route r = new Run(name, a, price).goAll(goals);
		r.goals.clear();
		r.goals.add(name);
		r.goalQuests.clear();
		r.cape = name;
		r.capeTotal = parts.size();
		r.capeDone = parts.size() - goals.size();
		return r;
	}

	/** One diary task and what you're still missing for it (empty when you could do it now). */
	public static class DiaryTaskState
	{
		public String task;
		public final List<String> missing = new ArrayList<>();
	}

	/** Every task of a diary, with what your account still lacks for each. */
	public List<DiaryTaskState> diaryTasks(String key, Account a)
	{
		List<DiaryTaskState> out = new ArrayList<>();
		Set<String> done = impliedDone(a);
		for (GameData.DiaryTask t : data.diaryTasks.getOrDefault(key, Collections.emptyList()))
		{
			DiaryTaskState s = new DiaryTaskState();
			s.task = t.task;
			for (Req r : t.requires)
			{
				if (!has(r, a, done))
				{
					s.missing.add(describe(r));
				}
			}
			out.add(s);
		}
		return out;
	}

	/** Combat Achievement tiers, lowest first. */
	public List<String> caTiers()
	{
		return new ArrayList<>(data.caTiers.keySet());
	}

	/**
	 * A Combat Achievements tier: the points still needed, and unfinished tasks to get them. Tasks at
	 * monsters you can fight now come first, then lower tiers (easier) and kill-count tasks; within that,
	 * tasks at the same monster go together, so one trip covers several.
	 */
	public Route planCa(String tier, Account a, ToLongFunction<String> price)
	{
		Route r = new Route();
		r.goal = "Combat Achievements: " + tier;
		r.goals.add(r.goal);
		Route.CaPlan p = new Route.CaPlan();
		r.ca = p;
		p.tier = tier;
		GameData.CaTier t = data.caTiers.get(tier);
		p.need = t == null ? 0 : t.required;
		int have = 0;
		for (GameData.CaTask c : data.caTasks)
		{
			if (a.caDone.contains(c.id))
			{
				have += caPoints(c.tier);
			}
		}
		p.have = a.caPoints != null ? a.caPoints : have;
		p.left = Math.max(0, p.need - p.have);
		if (p.left == 0)
		{
			return r;
		}
		List<String> tiers = caTiers();
		int top = tiers.indexOf(tier);
		Map<String, Route.CaPick> byMonster = new HashMap<>();
		List<Route.CaPick> all = new ArrayList<>();
		Map<String, Distance> access = new HashMap<>();
		for (GameData.CaTask c : data.caTasks)
		{
			if (a.caDone.contains(c.id) || tiers.indexOf(c.tier) > top)
			{
				continue;
			}
			Route.CaPick k = new Route.CaPick();
			k.name = c.name;
			k.tier = c.tier;
			k.points = caPoints(c.tier);
			k.monster = c.monster;
			k.type = c.type;
			k.task = c.task;
			String boss = caBoss(c.monster);
			if (boss != null)
			{
				Distance d = access.computeIfAbsent(boss, b -> distance("boss", b, b, a, price, false));
				k.ready = d == null || d.ready;
				k.access = d == null ? "ready now" : d.text();
			}
			all.add(k);
		}
		// how easy each monster is: ready first, then by its lowest-tier task
		Map<String, Integer> monsterRank = new HashMap<>();
		for (Route.CaPick k : all)
		{
			int rank = (k.ready || k.access == null ? 0 : 100) + tiers.indexOf(k.tier) * 10;
			monsterRank.merge(k.monster, rank, Math::min);
		}
		all.sort(Comparator.<Route.CaPick>comparingInt(k -> (k.ready || k.access == null ? 0 : 1))
			.thenComparingInt(k -> tiers.indexOf(k.tier))
			.thenComparingInt(k -> monsterRank.get(k.monster))
			.thenComparing(k -> k.monster)
			.thenComparingInt(k -> "Kill Count".equals(k.type) ? 0 : 1));
		for (Route.CaPick k : all)
		{
			if (p.picked >= p.left + 20)
			{
				break;
			}
			p.picks.add(k);
			p.picked += k.points;
		}
		return r;
	}

	private int caPoints(String tier)
	{
		GameData.CaTier t = data.caTiers.get(tier);
		return t == null ? 0 : t.points;
	}

	/** The boss a Combat Achievements monster maps to in the boss data, or null when there's none. */
	String caBoss(String monster)
	{
		if (monster == null || "None".equals(monster))
		{
			return null;
		}
		if (data.bosses.containsKey(monster))
		{
			return monster;
		}
		int colon = monster.indexOf(':');
		if (colon > 0 && data.bosses.containsKey(monster.substring(0, colon)))
		{
			return monster.substring(0, colon);
		}
		return null;
	}

	/** The route's full step-by-step plan, with quests for quest points and quests whose XP saves training. */
	public Route.Journey journey(Route r, Account a, ToLongFunction<String> price)
	{
		Route.QpPlan qp = planQuestPoints(r, a, price);
		return planJourney(r, a, qp, planXpQuests(r, a, price, qp));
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
		return plan(name, itemReqs(name), null, a, price);
	}

	/**
	 * Several goals planned together, as one route: what they share is done once. goals holds
	 * {kind, key} pairs, as the goal lists give them.
	 */
	public Route planGoals(List<String[]> goals, Account a, ToLongFunction<String> price)
	{
		if (goals.size() == 1)
		{
			return planGoal(goals.get(0)[0], goals.get(0)[1], a, price);
		}
		return new Run(MY_GOALS, a, price).goAll(goals);
	}

	public static final String MY_GOALS = "My goals";

	/** How far a goal is: what's left on its route. */
	public static class Distance
	{
		public String kind;
		public String key;
		public String name;
		public int quests;
		/** Levels to train by hand, after quest XP on the route. */
		public int levels;
		/** Other unmet requirements (quest points, combat level, unlocks), counted once each. */
		public int other;
		public boolean ready;

		/** For sorting: a quest counts as two levels of training, anything else as five. */
		public int score()
		{
			return quests * 2 + levels + other * 5;
		}

		public String text()
		{
			if (ready)
			{
				return "ready now";
			}
			List<String> parts = new ArrayList<>();
			if (quests > 0)
			{
				parts.add(quests + " quest" + (quests == 1 ? "" : "s"));
			}
			if (levels > 0)
			{
				parts.add(levels + " level" + (levels == 1 ? "" : "s"));
			}
			if (other > 0)
			{
				parts.add(other + " other");
			}
			return String.join(" · ", parts);
		}
	}

	/** The distance to one goal, or null when it's already done (the quest finished, the item owned). */
	public Distance distance(String kind, String key, String name, Account a, ToLongFunction<String> price)
	{
		return distance(kind, key, name, a, price, true);
	}

	/** Can the goal be done right now (not done yet, and nothing left in the way but the goal itself)? */
	public boolean readyNow(String kind, String key, Account a, ToLongFunction<String> price)
	{
		Distance d = distance(kind, key, key, a, price, false);
		return d != null && d.ready;
	}

	private Distance distance(String kind, String key, String name, Account a, ToLongFunction<String> price, boolean forList)
	{
		if ("ca".equals(kind))
		{
			// points, not a route: never "ready", never in the closest list
			return null;
		}
		if ("quest".equals(kind) || "diary".equals(kind))
		{
			if (impliedDone(a).contains(key))
			{
				return null;
			}
		}
		else if ("item".equals(kind) && a.owns(key))
		{
			return null;
		}
		else if ("skill".equals(kind))
		{
			String[] p = key.split(":");
			if (a.level(p[0]) >= Integer.parseInt(p[1]))
			{
				return null;
			}
		}
		Route r = planGoal(kind, key, a, price);
		if (forList && "boss".equals(kind) && r.quests.isEmpty() && r.skills.isEmpty() && r.others.isEmpty() && r.qp == null && r.combat == null)
		{
			// a boss with no requirements says nothing about how close you are: it's down to your gear and levels
			return null;
		}
		Distance d = new Distance();
		d.kind = kind;
		d.key = key;
		d.name = name;
		List<Route.QuestStep> todo = r.todo();
		d.quests = todo.size();
		for (Route.SkillNeed n : r.skills)
		{
			d.levels += Math.max(0, Math.max(1, n.train) - n.have);
		}
		d.other = (r.qp != null && !r.qp.met() ? 1 : 0) + (r.combat != null && !r.combat.met() ? 1 : 0)
			+ (int) r.others.stream().filter(o -> !o.met && o.blocking).count();
		// a quest goal you can start now has only itself left to do
		boolean onlyItself = d.quests == 0 || d.quests == 1 && todo.get(0).key.equals(key);
		d.ready = onlyItself && d.levels == 0 && d.other == 0;
		// an item or boss you can already get says nothing about what to work towards
		if (forList && d.ready && ("item".equals(kind) || "boss".equals(kind)))
		{
			return null;
		}
		return d;
	}

	/** Goals ({kind, key, name}) sorted closest first; done ones are left out. */
	public List<Distance> closest(List<String[]> goals, Account a, ToLongFunction<String> price, int limit)
	{
		List<Distance> out = new ArrayList<>();
		for (String[] g : goals)
		{
			try
			{
				Distance d = distance(g[0], g[1], g[2], a, price);
				if (d != null)
				{
					out.add(d);
				}
			}
			catch (RuntimeException e)
			{
				// a goal the data can't plan is simply not listed
			}
		}
		out.sort(Comparator.comparing((Distance d) -> !d.ready).thenComparingInt(Distance::score).thenComparing(d -> d.name));
		return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
	}

	/**
	 * For an item that can't be bought but whose parts can (e.g. the abyssal tentacle: an abyssal whip
	 * and a kraken tentacle), the parts to buy, {item, qty, price each}, following recipes down for parts
	 * that are themselves made. Null when the item can be bought, has no recipe, or a part can't be bought
	 * (and always for an ironman).
	 */
	public List<Object[]> buyParts(String item, Account a, ToLongFunction<String> price)
	{
		if (a.ironman || price.applyAsLong(item) >= 0)
		{
			return null;
		}
		List<Object[]> out = new ArrayList<>();
		return addParts(item, 1, price, out, 0) ? out : null;
	}

	private boolean addParts(String item, int qty, ToLongFunction<String> price, List<Object[]> out, int depth)
	{
		long p = depth > 0 ? price.applyAsLong(item) : -1;
		if (p >= 0)
		{
			out.add(new Object[]{item, qty, p});
			return true;
		}
		GameData.Item it = data.items.get(item);
		if (it == null || it.recipes.isEmpty() || depth > 3)
		{
			return false;
		}
		for (GameData.Material m : it.recipes.get(0).materials)
		{
			if (!addParts(m.item, qty * Math.max(1, m.qty), price, out, depth + 1))
			{
				return false;
			}
		}
		return !out.isEmpty();
	}

	/** The skills a made item's recipes need, down the parts (e.g. Crafting to make it), as text; empty for none. */
	public List<String> recipeSkills(String item)
	{
		List<String> out = new ArrayList<>();
		GameData.Item it = data.items.get(item);
		if (it != null && !it.recipes.isEmpty())
		{
			for (Req s : it.recipes.get(0).skills)
			{
				out.add(s.level + " " + s.skill);
			}
		}
		return out;
	}

	/** A goal worth working towards: how close it is, and why it helps. */
	public static class Suggestion
	{
		public Distance distance;
		/** How many other goals need it (quests, diaries), or gear setups that recommend it (items). */
		public int uses;
		public String why;
		public double score;
	}

	/** Quest or diary key -> how many other quests, diaries and bosses have it on their route. */
	private Map<String, Integer> questUses;
	/** Item -> how many Slayer tasks and bosses list it in the Wiki's recommended gear. */
	private Map<String, Integer> itemUses;

	/**
	 * How often each quest is on another goal's route, planned from a fresh account so every
	 * prerequisite counts. Worked out once; it depends only on the data.
	 */
	private synchronized Map<String, Integer> questUses(List<String[]> goals, ToLongFunction<String> price)
	{
		if (questUses == null)
		{
			Map<String, Integer> uses = new HashMap<>();
			Account fresh = new Account();
			fresh.members = true;
			for (String[] g : goals)
			{
				// items are left out: hundreds of them share a few quests, which would drown the count
				if (!"quest".equals(g[0]) && !"diary".equals(g[0]) && !"boss".equals(g[0]))
				{
					continue;
				}
				try
				{
					for (Route.QuestStep q : planGoal(g[0], g[1], fresh, price).quests)
					{
						if (!q.key.equals(g[1]))
						{
							uses.merge(q.key, 1, Integer::sum);
						}
					}
				}
				catch (RuntimeException e)
				{
					// a goal the data can't plan adds nothing
				}
			}
			questUses = uses;
		}
		return questUses;
	}

	private synchronized Map<String, Integer> itemUses()
	{
		if (itemUses == null)
		{
			Map<String, Integer> uses = new HashMap<>();
			List<List<GameData.GearStyle>> setups = new ArrayList<>();
			data.tasks.values().forEach(t -> setups.add(t.styles));
			data.bosses.values().forEach(b -> setups.add(b.styles));
			for (List<GameData.GearStyle> styles : setups)
			{
				Set<String> seen = new HashSet<>();
				for (GameData.GearStyle st : styles)
				{
					for (List<GameData.GearPick> picks : st.slots.values())
					{
						for (GameData.GearPick p : picks)
						{
							seen.add(p.item);
							seen.addAll(p.or);
						}
					}
				}
				seen.forEach(i -> uses.merge(i, 1, Integer::sum));
			}
			itemUses = uses;
		}
		return itemUses;
	}

	/**
	 * Goals that open up the most for this account and are within reach: quests and diaries that many
	 * other goals need, and items many Slayer tasks and bosses recommend. Ranked by how much each
	 * opens against how far away it is; done and owned ones are left out.
	 */
	public List<Suggestion> suggestions(List<String[]> goals, Account a, ToLongFunction<String> price, int limit)
	{
		Map<String, Integer> qu = questUses(goals, price);
		Map<String, Integer> iu = itemUses();
		List<Suggestion> out = new ArrayList<>();
		for (String[] g : goals)
		{
			boolean quest = "quest".equals(g[0]) || "diary".equals(g[0]);
			if (!quest && !"item".equals(g[0]))
			{
				continue;
			}
			int uses = quest ? qu.getOrDefault(g[1], 0) : iu.getOrDefault(g[1], 0);
			if (uses < 3)
			{
				continue;
			}
			Distance d;
			try
			{
				d = distance(g[0], g[1], g[2], a, price);
			}
			catch (RuntimeException e)
			{
				continue;
			}
			if (d == null)
			{
				continue;
			}
			// boss drops aren't "close" however few quests stand in the way: the distance doesn't count kills
			if (!quest && !planGoal(g[0], g[1], a, price).kills.isEmpty())
			{
				continue;
			}
			Suggestion sg = new Suggestion();
			sg.distance = d;
			sg.uses = uses;
			sg.why = quest ? "needed for " + uses + " quests, diaries, bosses" : "gear for " + uses + " Slayer tasks, bosses";
			// a goal's worth grows slower than its count; distance counts in full
			sg.score = Math.sqrt(uses) / (2.0 + d.score());
			out.add(sg);
		}
		out.sort(Comparator.comparingDouble((Suggestion x) -> -x.score).thenComparing(x -> x.distance.name));
		return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
	}

	/** An item, and what it takes to wear it, so a bought item is not shown as ready when you cannot use it. */
	private List<Req> itemReqs(String name)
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
		return reqs;
	}

	/** Quests whose rewards include the item, from the Wiki's rewards boxes. */
	public List<String> rewardQuests(String item)
	{
		if (rewardFrom == null)
		{
			Map<String, List<String>> m = new HashMap<>();
			data.quests.forEach((k, q) -> q.rewardItems.forEach(ri -> m.computeIfAbsent(ri.name, x -> new ArrayList<>()).add(k)));
			rewardFrom = m;
		}
		return rewardFrom.getOrDefault(item, Collections.emptyList());
	}

	/** Every quest reward item, for the goal list. */
	public Set<String> rewardItemNames()
	{
		rewardQuests("");
		return rewardFrom.keySet();
	}

	private volatile Map<String, List<String>> rewardFrom;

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
				return r.text != null ? r.text.replaceAll("\\s+", " ").trim() : "?";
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
		/** Every skill requirement with what needs it, to weigh against quest experience gained before it. */
		final List<Object[]> skillReqs = new ArrayList<>();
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
			skillReqs.add(new Object[]{s, level, why});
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
			o.text = text == null ? null : text.replaceAll("\\s+", " ").trim();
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

		/** How far off a quest is: done ones first, then by how many of its requirements are unmet. */
		int questUnmet(String key)
		{
			GameData.Quest q = data.quests.get(key);
			return q == null ? 999 : done.contains(key) ? -1 : (int) q.requires.stream().filter(x -> !has(x)).count();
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
			// an ironman can't use the Grand Exchange: for them nothing is bought there
			boolean tradeable = !acc.ironman && price.applyAsLong(name) >= 0;
			boolean dropsFromBoss = it != null && !it.drops.isEmpty();
			Route.ItemStep step = new Route.ItemStep();
			step.item = name;
			step.qty = qty;
			step.why = why;
			if (depth > 0 && !dropsFromBoss && tradeable)
			{
				step.how = "buy";
			}
			else if (!tradeable && !rewardQuests(name).isEmpty())
			{
				// a quest gives it, or lets you buy it afterwards: do the closest such quest
				String key = rewardQuests(name).stream().min(Comparator.comparingInt(this::questUnmet)).get();
				addQuest(key, false);
				GameData.RewardItem ri = data.quests.get(key).rewardItems.stream().filter(x -> x.name.equals(name)).findFirst().get();
				step.how = "buy".equals(ri.how) ? "claim" : "reward";
				step.from = data.quests.get(key).name;
				step.note = ri.text;
			}
			else if (!tradeable && data.shopRewards.containsKey(name) && (it == null || it.recipes.isEmpty()))
			{
				// bought with a minigame's points: earn them there
				GameData.ShopReward sr = data.shopRewards.get(name);
				step.how = "earn";
				step.from = sr.shop;
				step.note = sr.costText();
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
				step.how = tradeable ? "buy" : acc.ironman && price.applyAsLong(name) >= 0 ? "gather" : "obtain";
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

		/**
		 * Count the experience the route's quests give. Quests are done in route order, so a requirement
		 * is helped only by quests before the one that needs it; requirements of the goal itself (a boss,
		 * an item) come after every quest. The level to train to is the lowest that, with those rewards,
		 * meets every requirement.
		 */
		void questXp()
		{
			Map<String, Integer> at = new HashMap<>();
			List<Route.QuestStep> todo = new ArrayList<>();
			for (Route.QuestStep q : out.quests)
			{
				if (!q.done)
				{
					at.put(q.name, todo.size());
					todo.add(q);
				}
			}
			for (Route.QuestStep q : todo)
			{
				GameData.Quest gq = data.quests.get(q.key);
				for (String c : gq.xpChoices)
				{
					out.xpChoices.add(q.name + ": " + c);
				}
				if ("none".equals(acc.lamps))
				{
					gq.lamps.forEach(lp -> out.xpChoices.add(q.name + ": " + lp.text));
				}
			}
			for (Route.SkillNeed s : skills.values())
			{
				double base = 0;
				for (Object[] r : skillReqs)
				{
					if (!s.skill.equals(r[0]))
					{
						continue;
					}
					Integer point = at.get((String) r[2]);
					int upTo = point != null ? point : todo.size();
					double gained = 0;
					for (int i = 0; i < upTo; i++)
					{
						Double x = data.quests.get(todo.get(i).key).xpReward.get(s.skill);
						if (x != null)
						{
							gained += x;
							if ((int) r[1] == s.level && !s.helpedBy.contains(todo.get(i).name))
							{
								s.helpedBy.add(todo.get(i).name);
							}
						}
					}
					base = Math.max(base, xpForLevel((int) r[1]) - gained);
				}
				double have = startXp(acc, s.skill);
				s.train = base <= have ? s.have : levelForXp(base - 0.5) + (xpForLevel(levelForXp(base - 0.5)) < base ? 1 : 0);
				s.train = Math.max(s.train, 1);
				if (s.train >= s.level)
				{
					s.train = s.level;
					s.helpedBy.clear();
				}
			}
		}

		Route go(List<Req> requires, String goalQuest)
		{
			addReqs(requires, goal);
			if (goalQuest != null)
			{
				addQuest(goalQuest, false);
				out.goalQuests.put(goalQuest, data.quests.get(goalQuest).name);
			}
			out.goals.add(goal);
			return finish();
		}

		/** Several goals in one route: {kind, key} each, in the order given. */
		Route goAll(List<String[]> goals)
		{
			for (String[] g : goals)
			{
				if ("boss".equals(g[0]))
				{
					addBoss(g[1], g[1]);
					out.goals.add(g[1]);
				}
				else if ("item".equals(g[0]))
				{
					addReqs(itemReqs(g[1]), g[1]);
					out.goals.add(g[1]);
				}
				else if ("skill".equals(g[0]))
				{
					addReqs(skillReqs(g[1]), skillGoalName(g[1]));
					out.goals.add(skillGoalName(g[1]));
				}
				else if ("cape".equals(g[0]))
				{
					Set<String> doneNow = impliedDone(acc);
					for (String p : capeParts(g[1]))
					{
						if (!doneNow.contains(p))
						{
							addQuest(p, false);
						}
					}
					out.goals.add(CAPES.getOrDefault(g[1], g[1]));
				}
				else if (data.quests.containsKey(g[1]))
				{
					addQuest(g[1], false);
					out.goalQuests.put(g[1], data.quests.get(g[1]).name);
					out.goals.add(data.quests.get(g[1]).name);
				}
			}
			return finish();
		}

		Route finish()
		{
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
			questXp();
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
