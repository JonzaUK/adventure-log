package com.adventurelog.slayer;

import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import java.util.List;
import java.util.Locale;

/**
 * Rough damage per second of a gear set against one monster, from the standard OSRS formulas the
 * Wiki documents (Maximum melee hit, Maximum ranged hit, Combat: accuracy). Assumes no potions or
 * prayers, an aggressive (melee) or accurate (ranged) style, a standard spell for Magic, and that
 * the player is on task. Of the special effects only the Slayer helmet / black mask and the salve
 * amulet are counted; for anything finer the panel links to the Wiki DPS calculator.
 */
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
		public String how;
	}

	static double hitChance(long attack, long defence)
	{
		return attack > defence ? 1 - (defence + 2.0) / (2.0 * (attack + 1)) : attack / (2.0 * (defence + 1));
	}

	private static int def(GameData.Monster m, String key)
	{
		Integer v = m.defence.get(key);
		return v != null ? v : 0;
	}

	private static boolean has(List<String> items, String prefix)
	{
		return items.stream().anyMatch(i -> i != null && i.toLowerCase(Locale.ROOT).startsWith(prefix));
	}

	/** items: the set's item names; family: Melee, Ranged or Magic; spell: for Magic, the spell cast. */
	public static Result of(String family, List<String> items, GameData.Monster m, Account a, SlayerAdvisor.Build b, GameData.Spell spell)
	{
		boolean helm = has(items, "slayer helmet") || has(items, "black mask");
		boolean imbuedHelm = items.stream().anyMatch(i -> i != null && i.toLowerCase(Locale.ROOT).matches("(slayer helmet|black mask).*\\(i\\).*"));
		boolean undead = m.attributes.stream().anyMatch(x -> x.equalsIgnoreCase("undead"));
		boolean salve = undead && has(items, "salve amulet");
		boolean salveE = salve && items.stream().anyMatch(i -> i != null && i.toLowerCase(Locale.ROOT).matches("salve amulet.*\\((e|ei)\\).*"));
		int defLevel = m.defenceLevel != null ? m.defenceLevel : 1;
		int speed = b.speed > 0 ? b.speed : 4;
		Result r = new Result();
		long attackRoll;
		long defenceRoll;
		if ("Ranged".equals(family))
		{
			int eff = a.level("Ranged") + 3 + 8;
			attackRoll = (long) eff * (b.attack + 64);
			r.maxHit = (int) Math.floor(0.5 + eff * (b.strength + 64) / 640.0);
			if (salve)
			{
				attackRoll = (long) (attackRoll * (salveE ? 1.2 : 7 / 6.0));
				r.maxHit = (int) (r.maxHit * (salveE ? 1.2 : 7 / 6.0));
			}
			else if (imbuedHelm)
			{
				attackRoll = (long) (attackRoll * 1.15);
				r.maxHit = (int) (r.maxHit * 1.15);
			}
			Integer rd = m.defence.get("standard_range") != null ? m.defence.get("standard_range") : m.defence.get("range");
			defenceRoll = (long) (defLevel + 9) * ((rd != null ? rd : 0) + 64);
			r.how = "Ranged, accurate";
		}
		else if ("Magic".equals(family))
		{
			if (spell == null || spell.damage == null)
			{
				return null;
			}
			int eff = a.level("Magic") + 9;
			attackRoll = (long) eff * (b.attack + 64);
			double dmg = 1 + b.magicDamage / 100.0;
			if (salve)
			{
				dmg += salveE ? 0.2 : 0.15;
				attackRoll = (long) (attackRoll * (salveE ? 1.2 : 1.15));
			}
			else if (imbuedHelm)
			{
				dmg += 0.15;
				attackRoll = (long) (attackRoll * 1.15);
			}
			r.maxHit = (int) Math.floor(spell.damage * dmg);
			if (m.weakness != null && m.weaknessPct != null && spell.element.equalsIgnoreCase(m.weakness))
			{
				r.maxHit = (int) Math.floor(r.maxHit * (1 + m.weaknessPct / 100.0));
			}
			int magicLevel = m.magicLevel != null ? m.magicLevel : 1;
			defenceRoll = (long) (magicLevel + 9) * (def(m, "magic") + 64);
			speed = 5;
			r.how = spell.name;
		}
		else
		{
			int effAtt = a.level("Attack") + 8;
			int effStr = a.level("Strength") + 3 + 8;
			r.maxHit = (effStr * (b.strength + 64) + 320) / 640;
			attackRoll = (long) effAtt * (b.attack + 64);
			if (salve)
			{
				double f = salveE ? 1.2 : 7 / 6.0;
				attackRoll = (long) (attackRoll * f);
				r.maxHit = (int) (r.maxHit * f);
			}
			else if (helm)
			{
				attackRoll = attackRoll * 7 / 6;
				r.maxHit = r.maxHit * 7 / 6;
			}
			defenceRoll = (long) (defLevel + 9) * (def(m, b.attackType.toLowerCase(Locale.ROOT)) + 64);
			r.how = b.attackType + ", aggressive";
		}
		r.accuracy = hitChance(attackRoll, defenceRoll);
		r.dps = r.accuracy * (r.maxHit / 2.0) / (speed * 0.6);
		return r;
	}
}
