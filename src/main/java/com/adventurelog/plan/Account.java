package com.adventurelog.plan;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** What the planner knows about the player: read from the client by the plugin, or built by tests. */
public class Account
{
	public final Map<String, Integer> levels = new HashMap<>();
	/** Exact experience by skill, when known (from the client); otherwise the start of each level is assumed. */
	public final Map<String, Integer> xp = new HashMap<>();
	public final Set<String> done = new HashSet<>();
	public final Set<String> started = new HashSet<>();
	/** Diaries with every task done whose reward hasn't been claimed yet (they count as done). */
	public final Set<String> unclaimed = new HashSet<>();
	/** Quest points from the client; null when unknown (then estimated from completed quests). */
	public Integer qp;
	public Integer kudos;
	public boolean ironman;
	/** Members account, or null if not known (then members quests are suggested too). */
	public Boolean members;
	/** Where lamp and choice XP goes: "auto" (where it saves the most training), "none", or a skill's name. */
	public String lamps = "auto";
	/** Item name -> quantity across bank, equipment and inventory. Empty until the bank has been opened. */
	public final Map<String, Integer> owned = new HashMap<>();
	public boolean bankSeen;
	/** Rigour and Augury unlocked (from the client's varbits). */
	/** Combat Achievement task ids done, and points (null when not known, e.g. outside the game). */
	public final Set<Integer> caDone = new HashSet<>();
	public Integer caPoints;
	public boolean rigour;
	public boolean augury;
	/** DPS counts the best offensive prayer you have, and a combat potion (settings). */
	public boolean dpsPrayers = true;
	public boolean dpsPotions = true;
	/** Plan boostable requirements with a boost you can buy instead of training the last few levels. */
	public boolean boosts = true;
	/** Slayer reward points and tasks done in a row (null when not known), and rewards you've bought (by name). */
	public Integer slayerPoints;
	public Integer slayerStreak;
	public final Set<String> slayerUnlocks = new HashSet<>();
	/** Whether the plugin could read your Slayer rewards (in the game). */
	public boolean slayerRewardsKnown;

	/** A copy to try things on (the planner's "what if you bought this"). */
	public Account copy()
	{
		Account c = new Account();
		c.levels.putAll(levels);
		c.xp.putAll(xp);
		c.done.addAll(done);
		c.started.addAll(started);
		c.unclaimed.addAll(unclaimed);
		c.qp = qp;
		c.kudos = kudos;
		c.ironman = ironman;
		c.members = members;
		c.lamps = lamps;
		c.owned.putAll(owned);
		c.bankSeen = bankSeen;
		c.caDone.addAll(caDone);
		c.caPoints = caPoints;
		c.rigour = rigour;
		c.augury = augury;
		c.dpsPrayers = dpsPrayers;
		c.dpsPotions = dpsPotions;
		c.boosts = boosts;
		c.slayerPoints = slayerPoints;
		c.slayerStreak = slayerStreak;
		c.slayerUnlocks.addAll(slayerUnlocks);
		c.slayerRewardsKnown = slayerRewardsKnown;
		return c;
	}

	public int level(String skill)
	{
		Integer v = levels.get(skill);
		return v != null ? v : "Hitpoints".equals(skill) ? 10 : 1;
	}

	public boolean owns(String item)
	{
		return owned.getOrDefault(item, 0) > 0;
	}
}
