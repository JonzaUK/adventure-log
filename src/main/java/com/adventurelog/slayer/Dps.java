package com.adventurelog.slayer;

import com.adventurelog.data.GameData;
import com.adventurelog.dps.DpsEngine;
import com.adventurelog.plan.Account;
import java.util.List;

/** A gear set's DPS against a task's monster: a thin bridge from the Slayer advisor to {@link DpsEngine}. */
public final class Dps
{
	private Dps()
	{
	}

	public static class Result
	{
		public double dps;
		public int maxHit;
		public double accuracy;
		public double ttk;
		public String how;
		public List<String> effects;
	}

	/** items: the set's item names; family: Melee, Ranged or Magic; spell: for Magic, the spell cast. */
	public static Result of(String family, List<String> items, GameData.Monster m, Account a, SlayerAdvisor.Build b, GameData.Spell spell)
	{
		DpsEngine.Setup s = new DpsEngine.Setup();
		s.onTask = !m.offTask;
		s.family = family;
		s.attackType = b.attackType != null ? b.attackType.toLowerCase(java.util.Locale.ROOT) : "slash";
		s.items.addAll(items);
		s.attackBonus = b.attack;
		s.strengthBonus = b.strength;
		s.magicDamage = b.magicDamage;
		s.speed = b.speed;
		s.spell = spell;
		DpsEngine.Result e = DpsEngine.calc(s, m, a);
		if (e == null)
		{
			return null;
		}
		Result r = new Result();
		r.dps = e.dps;
		r.maxHit = e.maxHit;
		r.accuracy = e.accuracy;
		r.ttk = e.ttk;
		r.how = e.how;
		r.effects = e.effects;
		return r;
	}
}
