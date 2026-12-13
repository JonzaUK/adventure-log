package com.adventurelog.plan;

import java.util.ArrayList;
import java.util.List;

/** A planned route to one goal, as the panel shows it. */
public class Route
{
	public String goal;
	public final List<QuestStep> quests = new ArrayList<>();
	public QuestStep next;
	public final List<SkillNeed> skills = new ArrayList<>();
	public Need qp;
	public Need combat;
	public final List<Other> others = new ArrayList<>();
	public final List<String> choices = new ArrayList<>();
	public final List<String> kills = new ArrayList<>();
	public final List<ItemStep> steps = new ArrayList<>();
	/** Quests on the route whose rewards let you choose the skill (lamps etc.): "Quest: reward". Not counted. */
	public final List<String> xpChoices = new ArrayList<>();
	public Journey journey;
	/** For a cape goal: its name, and how many of its quests or diaries are done out of how many. */
	public String cape;
	/** For a skill level goal: the skill. */
	public String skillGoal;
	public int capeDone;
	public int capeTotal;
	/** For a Combat Achievements tier goal. */
	public CaPlan ca;

	public static class CaPlan
	{
		public String tier;
		public int have;
		public int need;
		/** Points still to earn (0 when the tier is reached). */
		public int left;
		/** Unfinished tasks to do, best first, enough to reach the tier (and a few spare). */
		public final List<CaPick> picks = new ArrayList<>();
		/** Points the picks add up to. */
		public int picked;
	}

	public static class CaPick
	{
		public String name;
		public String tier;
		public int points;
		public String monster;
		public String type;
		public String task;
		/** "ready now", or what's left on the monster's route ("2 quests · 5 levels"), or null when unknown. */
		public String access;
		public boolean ready;
	}
	/** The goals this route is for (one, or several planned together). */
	public final List<String> goals = new ArrayList<>();
	/** Goals that are quests: key -> name. */
	public final java.util.Map<String, String> goalQuests = new java.util.LinkedHashMap<>();

	/**
	 * The whole way to the goal as one ordered list (see Planner.planJourney): the route's quests, the quests
	 * for quest points and the quests whose XP saves training, with a training step only where the next
	 * quest can't be done without it, and only for the levels the quests before it don't give.
	 */
	public static class Journey
	{
		public final List<Step> steps = new ArrayList<>();
		/** Quests that couldn't be fitted in (e.g. not enough quest points on a free account), with why. */
		public final List<String> stuck = new ArrayList<>();
		/** Levels trained by hand along the way, by skill. */
		public final java.util.Map<String, Integer> trained = new java.util.LinkedHashMap<>();
		/** Levels the quests' XP gives along the way, by skill (sum of levels gained from rewards). */
		public final java.util.Map<String, Integer> fromQuests = new java.util.LinkedHashMap<>();
		/** Hours of training on the way, at efficient rates; skills with no rate aren't counted (see noRate). */
		public double trainHours;
		public final java.util.Set<String> noRate = new java.util.LinkedHashSet<>();

		public int quests()
		{
			return (int) steps.stream().filter(s -> s.quest != null).count();
		}

		public Step first()
		{
			return steps.isEmpty() ? null : steps.get(0);
		}

		/** The plan as plain text, one numbered step a line, for pasting into a chat. */
		public String toText(String goal)
		{
			StringBuilder b = new StringBuilder("Route to ").append(goal).append(" (Adventure Log)\n");
			int i = 1;
			for (Step s : steps)
			{
				b.append(i++).append(". ").append(s.text());
				if (s.quest != null && !s.levels.isEmpty())
				{
					b.append(" (takes you to ").append(s.levelText()).append(')');
				}
				if ("qp".equals(s.reason))
				{
					b.append(" (+").append(s.qpGain).append(" QP)");
				}
				for (Boost x : s.boosts)
				{
					b.append(" (").append(x.text()).append(')');
				}
				b.append('\n');
			}
			return b.toString();
		}
	}

	public static class Step
	{
		/** quest, start (only start the quest), train, combat, final (the goal's own requirements). */
		public String kind;
		public QuestStep quest;
		/** Why a quest is here: route (on the way to the goal), qp (for quest points), xp (its XP saves training). */
		public String reason;
		/** For train / final: skill -> {from, to}. For a quest: the levels its XP reward takes you through. */
		public final java.util.Map<String, int[]> levels = new java.util.LinkedHashMap<>();
		/** A quest's fixed XP reward. */
		public final java.util.Map<String, Double> xp = new java.util.LinkedHashMap<>();
		/** Lamp and choice XP the plan spends, by skill. */
		public final java.util.Map<String, Double> lamps = new java.util.LinkedHashMap<>();
		/** Lamps no skill on the route needs: keep them for later. */
		public int lampsKept;
		public int qpGain;
		/** Quest points you have after this step. */
		public int qpAfter;
		/** What a training step is for. */
		public String forWhat;
		/** For combat: the level needed and the level you'd be. */
		public int need;
		public int have;
		public boolean boostable;
		/** The goal this step finishes, if it's one of the goals. */
		public String completes;
		/** For kind "kill": the boss. */
		public String boss;
		/** For kind "item": how to get the item. */
		public ItemStep item;
		/** For a training step: hours at efficient rates (null when a skill on it has no rate). */
		public Double hours;
		/** Boosts this quest's requirements lean on: drink or eat them before starting it. */
		public List<Boost> boosts = new ArrayList<>();

		/** "Attack 1 → 30, Strength 1 → 30". */
		public String levelText()
		{
			StringBuilder b = new StringBuilder();
			levels.forEach((k, v) -> b.append(b.length() > 0 ? ", " : "").append(k).append(' ').append(v[0]).append(" \u2192 ").append(v[1]));
			return b.toString();
		}

		static String itemText(ItemStep it)
		{
			String n = (it.qty > 1 ? it.qty + " × " : "") + it.item;
			switch (it.how == null ? "" : it.how)
			{
				case "buy":
					return "Buy " + n;
				case "make":
					return "Make " + n;
				case "drop":
					return "Get " + n + " from " + it.from;
				case "reward":
					return "Get " + n + " (a reward from " + it.from + ")";
				case "claim":
					return "Claim " + n + " (after " + it.from + ")";
				case "earn":
					return "Earn " + it.note + " for " + n + " (" + it.from + ")";
				case "gather":
					return "Gather or get " + n + " yourself";
				default:
					return "Get " + n;
			}
		}

		/** What the step says to do, in a line. */
		public String text()
		{
			switch (kind)
			{
				case "quest":
					return quest.name;
				case "start":
					return "Start " + quest.name;
				case "kill":
					return "Kill " + boss + (forWhat != null && !forWhat.equals(boss) ? " for " + forWhat : "");
				case "item":
					return itemText(item);
				case "combat":
					return levels.isEmpty() ? "Raise your combat level from " + have + " to " + need + " for " + forWhat
						: "Train " + levelText() + " for combat level " + need + " (" + forWhat + ")";
				default:
					return "Train " + levelText() + " for " + forWhat;
			}
		}
	}

	/** Quests off the route whose XP rewards replace some of the training (see Planner.planXpQuests). */
	public static class XpPlan
	{
		public final List<XpQuest> quests = new ArrayList<>();
		/** For each skill to train: the level to train to once these quests are done too. */
		public final java.util.Map<String, Integer> trainAfter = new java.util.LinkedHashMap<>();
	}

	public static class XpQuest
	{
		/** The quest and any prerequisites it needs first, prerequisites first. */
		public final List<QuestStep> chain = new ArrayList<>();
		/** XP the chain gives in the skills you need to train. */
		public final java.util.Map<String, Double> gives = new java.util.LinkedHashMap<>();
		/** Also in the quest points list. */
		public boolean alsoForQp;

		public QuestStep quest()
		{
			return chain.get(chain.size() - 1);
		}
	}

	/** Quests picked to earn the quest points a route needs (see Planner.planQuestPoints). */
	public static class QpPlan
	{
		/** In order, prerequisites first. */
		public final List<QuestStep> quests = new ArrayList<>();
		/** Levels those quests need that you don't have yet. */
		public final List<SkillNeed> skills = new ArrayList<>();
		/** Quest points you'll have after the route's own quests, before these. */
		public int base;
		public int gain;
		public int need;

		public boolean enough()
		{
			return base + gain >= need;
		}
	}

	/** How far along the route the account is, 0 to 100: done quests, met levels and owned items, or the cape's share. */
	public int percent(Account a)
	{
		if (cape != null)
		{
			return Math.round(capeDone * 100f / Math.max(1, capeTotal));
		}
		long levelsLeft = skills.stream().filter(sk -> !sk.met()).count();
		int total = quests.size() + skills.size() + steps.size();
		int got = quests.size() - todo().size() + (int) (skills.size() - levelsLeft)
			+ (int) steps.stream().filter(st -> a.owns(st.item)).count();
		return total == 0 ? 100 : Math.round(got * 100f / total);
	}

	public List<QuestStep> todo()
	{
		List<QuestStep> out = new ArrayList<>();
		for (QuestStep q : quests)
		{
			if (!q.done)
			{
				out.add(q);
			}
		}
		return out;
	}

	public static class QuestStep
	{
		public String key;
		public String name;
		public boolean done;
		public boolean startOnly;
		public boolean ready;
		public String unlocks;
		public List<String> missing = new ArrayList<>();
	}

	/** "Boost Thieving 58 -> 60 with a cup of tea". */
	public static class Boost
	{
		public final String skill;
		public final int from;
		public final int to;
		public final String item;

		public Boost(String skill, int from, int to, String item)
		{
			this.skill = skill;
			this.from = from;
			this.to = to;
			this.item = item;
		}

		public String text()
		{
			return "boost " + skill + " " + from + " → " + to + " with " + item;
		}
	}

	public static class SkillNeed
	{
		public String skill;
		public int level;
		public int have;
		public boolean boostable;
		public List<String> why = new ArrayList<>();
		/**
		 * The level you need to train to yourself, once the experience from the route's quests is counted
		 * (each requirement against what the quests before it give). Equal to level when quests give none.
		 */
		public int train;
		/** Quests on the route that give experience in this skill before it's needed. */
		public List<String> helpedBy = new ArrayList<>();

		public boolean met()
		{
			return have >= Math.max(1, train);
		}

		/** Levels the route's quests make up. */
		public int fromQuests()
		{
			return Math.max(0, level - Math.max(train, have));
		}
	}

	public static class Need
	{
		public int need;
		public int have;
		public boolean estimated;
		public String why;

		public boolean met()
		{
			return have >= need;
		}
	}

	public static class Other
	{
		public String text;
		public String why;
		public boolean met;
		public boolean blocking = true;
	}

	public static class ItemStep
	{
		public String item;
		public String how; // make, drop, buy, obtain, reward (given by a quest), claim (bought or taken after a quest), gather (ironman: no GE)
		public String from;
		/** For quest rewards: how the Wiki words it. */
		public String note;
		public int qty;
		public String why;
	}
}
