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
		public String how; // make, drop, buy, obtain
		public String from;
		public int qty;
		public String why;
	}
}
