package com.adventurelog.dps;

import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Damage per second of one gear set against one monster, written from the formulas the OSRS Wiki
 * documents (Maximum melee hit, Maximum ranged hit, Maximum magic hit, Combat: accuracy, and each
 * item's page for its effect). Not a copy of the Wiki's DPS calculator, whose code is GPL.
 *
 * Counted: boosted levels (potions), the best offensive prayer you have, attack style bonuses,
 * on-task Slayer helmet / black mask, salve amulets, void, and these effects: dragon hunter lance and
 * crossbow, arclight, keris, berserker necklace and obsidian armour with obsidian weapons,
 * inquisitor's, crystal armour with crystal bows, the twisted bow, powered staves (tridents,
 * sanguinesti staff, Tumeken's shadow), and elemental weaknesses.
 * Not counted: special attacks, bolt and other proc effects, set effects not named above, and raid-only rules.
 */
public final class DpsEngine
{
	private DpsEngine()
	{
	}

	/** One gear set's summed bonuses for the style it attacks with. */
	public static class Setup
	{
		/** Melee, Ranged or Magic. */
		public String family;
		/** stab, slash or crush for melee. */
		public String attackType = "slash";
		public List<String> items = new ArrayList<>();
		public int attackBonus;
		public int strengthBonus;
		public double magicDamage;
		/** Weapon speed in ticks (0: unknown, taken as 4). */
		public int speed;
		/** For Magic with a standard weapon: the spell. */
		public GameData.Spell spell;
		public boolean onTask = true;
	}

	public static class Result
	{
		public double dps;
		public int maxHit;
		public double accuracy;
		public int speed;
		/** Seconds to kill one, roughly (hitpoints / DPS). */
		public double ttk;
		/** e.g. "Slash, aggressive" or "Fire Bolt". */
		public String how;
		/** What was counted: "Piety", "Super combat potion", "Slayer helmet" and so on. */
		public List<String> effects = new ArrayList<>();
	}

	// ---------- levels, prayers and potions ----------

	/** {accuracy %, damage % (melee/ranged) or magic damage bonus %, name} of the best prayer the account has. */
	static Object[] prayer(String family, Account a)
	{
		int p = a.level("Prayer");
		if (!a.dpsPrayers)
		{
			return new Object[]{100, "Magic".equals(family) ? 0 : 100, null};
		}
		switch (family)
		{
			case "Ranged":
				if (p >= 74 && a.rigour)
				{
					return new Object[]{120, 123, "Rigour"};
				}
				return p >= 44 ? new Object[]{115, 115, "Eagle Eye"} : p >= 26 ? new Object[]{110, 110, "Hawk Eye"}
					: p >= 8 ? new Object[]{105, 105, "Sharp Eye"} : new Object[]{100, 100, null};
			case "Magic":
				if (p >= 77 && a.augury)
				{
					return new Object[]{125, 4, "Augury"};
				}
				return p >= 45 ? new Object[]{115, 2, "Mystic Might"} : p >= 27 ? new Object[]{110, 1, "Mystic Lore"}
					: p >= 9 ? new Object[]{105, 0, "Mystic Will"} : new Object[]{100, 0, null};
			default:
				boolean kr = a.done.contains("KINGS_RANSOM");
				if (p >= 70 && a.level("Defence") >= 70 && kr)
				{
					return new Object[]{120, 123, "Piety"};
				}
				if (p >= 60 && a.level("Defence") >= 65 && kr)
				{
					return new Object[]{115, 118, "Chivalry"};
				}
				return p >= 34 ? new Object[]{115, 115, "Incredible Reflexes + Ultimate Strength"}
					: p >= 25 ? new Object[]{110, 110, "Improved Reflexes + Superhuman Strength"}
					: p >= 7 ? new Object[]{105, 105, "Clarity of Thought + Burst of Strength"} : new Object[]{100, 100, null};
		}
	}

	/** A skill's level with the potion the setting allows: super combat, ranging or magic potion. */
	static int boosted(String skill, Account a, List<String> effects)
	{
		int base = a.level(skill);
		if (!a.dpsPotions)
		{
			return base;
		}
		switch (skill)
		{
			case "Attack":
			case "Strength":
				add(effects, "Super combat potion");
				return base + 5 + base * 15 / 100;
			case "Ranged":
				add(effects, "Ranging potion");
				return base + 4 + base / 10;
			case "Magic":
				add(effects, "Magic potion");
				return base + 4;
			default:
				return base;
		}
	}

	private static void add(List<String> l, String s)
	{
		if (s != null && !l.contains(s))
		{
			l.add(s);
		}
	}

	// ---------- gear tests ----------

	private static boolean wears(Setup s, String regex)
	{
		for (String i : s.items)
		{
			if (i != null && i.toLowerCase(Locale.ROOT).matches(regex))
			{
				return true;
			}
		}
		return false;
	}

	private static int count(Setup s, String regex)
	{
		int n = 0;
		for (String i : s.items)
		{
			if (i != null && i.toLowerCase(Locale.ROOT).matches(regex))
			{
				n++;
			}
		}
		return n;
	}

	private static String weapon(Setup s)
	{
		// the build lists slots in equipment order; the weapon is the one a weapon regex matches, else none
		for (String i : s.items)
		{
			if (i != null && i.toLowerCase(Locale.ROOT).matches(".*(bow|crossbow|blowpipe|dart|knife|staff|trident|sceptre|wand|shadow|"
				+ "whip|scimitar|sword|blade|mace|hammer|maul|lance|spear|halberd|scythe|rapier|dagger|keris|claws|axe|flail|tentacle|fang|arclight|"
				+ "emberlight|bludgeon|anchor|chainmace|sceptre|ballista|atlatl).*"))
			{
				return i.toLowerCase(Locale.ROOT);
			}
		}
		return "";
	}

	private static boolean is(GameData.Monster m, String attr)
	{
		return m.attributes.stream().anyMatch(x -> x.equalsIgnoreCase(attr));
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

	// ---------- the three styles ----------

	public static Result calc(Setup s, GameData.Monster m, Account a)
	{
		Result best = null;
		if ("Melee".equals(s.family))
		{
			for (String stance : new String[]{"aggressive", "accurate"})
			{
				Result r = melee(s, m, a, stance);
				best = best == null || r.dps > best.dps ? r : best;
			}
		}
		else if ("Ranged".equals(s.family))
		{
			for (String stance : new String[]{"rapid", "accurate"})
			{
				Result r = ranged(s, m, a, stance);
				best = best == null || r.dps > best.dps ? r : best;
			}
		}
		else
		{
			best = magic(s, m, a);
		}
		if (best != null)
		{
			best.ttk = best.dps > 0 && m.hp != null ? m.hp / best.dps : 0;
		}
		return best;
	}

	static Result melee(Setup s, GameData.Monster m, Account a, String stance)
	{
		Result r = new Result();
		Object[] pr = prayer("Melee", a);
		add(r.effects, (String) pr[2]);
		int att = boosted("Attack", a, r.effects);
		int str = boosted("Strength", a, r.effects);
		int effAtt = att * (int) pr[0] / 100 + ("accurate".equals(stance) ? 3 : 0) + 8;
		int effStr = str * (int) pr[1] / 100 + ("aggressive".equals(stance) ? 3 : 0) + 8;
		if (count(s, "void knight (top|robe|gloves)|elite void (top|robe)|void melee helm.*") >= 4)
		{
			effAtt = effAtt * 11 / 10;
			effStr = effStr * 11 / 10;
			add(r.effects, "Void melee");
		}
		long roll = (long) effAtt * (s.attackBonus + 64);
		int max = (effStr * (s.strengthBonus + 64) + 320) / 640;
		String w = weapon(s);
		boolean undead = is(m, "undead");
		// salve and the Slayer helmet don't stack; the salve wins
		if (undead && wears(s, "salve amulet.*\\(e.*"))
		{
			roll = roll * 6 / 5;
			max = max * 6 / 5;
			add(r.effects, "Salve amulet (e)");
		}
		else if (undead && wears(s, "salve amulet.*"))
		{
			roll = roll * 7 / 6;
			max = max * 7 / 6;
			add(r.effects, "Salve amulet");
		}
		else if (s.onTask && wears(s, "(slayer helmet|black mask).*"))
		{
			roll = roll * 7 / 6;
			max = max * 7 / 6;
			add(r.effects, "Slayer helmet (on task)");
		}
		if (is(m, "dragon") && w.startsWith("dragon hunter lance"))
		{
			roll = roll * 6 / 5;
			max = max * 6 / 5;
			add(r.effects, "Dragon hunter lance");
		}
		if (is(m, "demon") && w.startsWith("arclight"))
		{
			roll = roll * 17 / 10;
			max = max * 17 / 10;
			add(r.effects, "Arclight vs demons");
		}
		if (is(m, "kalphite") && w.startsWith("keris"))
		{
			max = max * 4 / 3;
			add(r.effects, "Keris vs kalphites");
		}
		if (w.matches("(toktz-xil-ak|toktz-xil-ek|tzhaar-ket-om|tzhaar-ket-em|toktz-mej-tal).*"))
		{
			if (count(s, "obsidian (helmet|platebody|platelegs)") == 3)
			{
				roll = roll * 11 / 10;
				max = max * 11 / 10;
				add(r.effects, "Obsidian armour");
			}
			if (wears(s, "berserker necklace.*"))
			{
				max = max * 6 / 5;
				add(r.effects, "Berserker necklace");
			}
		}
		if ("crush".equalsIgnoreCase(s.attackType))
		{
			int inq = count(s, "inquisitor's (great helm|hauberk|plateskirt)");
			if (inq > 0)
			{
				int pct = inq == 3 ? 25 : inq * 5; // tenths of a percent per piece, 2.5% for the set
				roll = roll * (1000 + pct) / 1000;
				max = max * (1000 + pct) / 1000;
				add(r.effects, "Inquisitor's");
			}
		}
		long defRoll = (long) ((m.defenceLevel != null ? m.defenceLevel : 1) + 9) * (def(m, s.attackType.toLowerCase(Locale.ROOT)) + 64);
		r.accuracy = hitChance(roll, defRoll);
		r.maxHit = max;
		r.speed = s.speed > 0 ? s.speed : 4;
		r.dps = r.accuracy * max / 2.0 / (r.speed * 0.6);
		r.how = cap(s.attackType) + ", " + stance;
		return r;
	}

	static Result ranged(Setup s, GameData.Monster m, Account a, String stance)
	{
		Result r = new Result();
		Object[] pr = prayer("Ranged", a);
		add(r.effects, (String) pr[2]);
		int lvl = boosted("Ranged", a, r.effects);
		int bonus = "accurate".equals(stance) ? 3 : 0;
		int effAtt = lvl * (int) pr[0] / 100 + bonus + 8;
		int effStr = lvl * (int) pr[1] / 100 + bonus + 8;
		if (count(s, "(elite )?void knight (top|robe|gloves)|(elite )?void (top|robe)|void ranger helm.*") >= 4)
		{
			boolean elite = count(s, "elite void (top|robe)") == 2;
			effAtt = effAtt * 11 / 10;
			effStr = elite ? effStr * 1125 / 1000 : effStr * 11 / 10;
			add(r.effects, elite ? "Elite void ranged" : "Void ranged");
		}
		long roll = (long) effAtt * (s.attackBonus + 64);
		int max = (int) Math.floor(0.5 + effStr * (s.strengthBonus + 64) / 640.0);
		String w = weapon(s);
		boolean undead = is(m, "undead");
		if (undead && wears(s, "salve amulet.*\\(ei\\).*"))
		{
			roll = roll * 6 / 5;
			max = max * 6 / 5;
			add(r.effects, "Salve amulet (ei)");
		}
		else if (undead && wears(s, "salve amulet.*\\(i\\).*"))
		{
			roll = roll * 7 / 6;
			max = max * 7 / 6;
			add(r.effects, "Salve amulet (i)");
		}
		else if (s.onTask && wears(s, "(slayer helmet|black mask).*\\(i\\).*"))
		{
			roll = roll * 23 / 20;
			max = max * 23 / 20;
			add(r.effects, "Slayer helmet (i) (on task)");
		}
		if (is(m, "dragon") && w.startsWith("dragon hunter crossbow"))
		{
			roll = roll * 13 / 10;
			max = max * 5 / 4;
			add(r.effects, "Dragon hunter crossbow");
		}
		if (w.startsWith("twisted bow"))
		{
			int mg = Math.min(250, m.magicLevel != null ? m.magicLevel : 1);
			int t = 3 * mg / 10;
			int acc = Math.min(140, 140 + Math.floorDiv(3 * mg - 10, 100) - (t - 100) * (t - 100) / 100);
			int dmg = Math.min(250, 250 + Math.floorDiv(3 * mg - 14, 100) - (t - 140) * (t - 140) / 100);
			roll = roll * acc / 100;
			max = max * dmg / 100;
			add(r.effects, "Twisted bow (" + acc + "% accuracy, " + dmg + "% damage)");
		}
		if (w.startsWith("bow of faerdhinen") || w.startsWith("crystal bow"))
		{
			int accPct = 0;
			int dmgPct = 0;
			if (wears(s, "crystal helm.*"))
			{
				accPct += 5;
				dmgPct += 25;
			}
			if (wears(s, "crystal body.*"))
			{
				accPct += 15;
				dmgPct += 75;
			}
			if (wears(s, "crystal legs.*"))
			{
				accPct += 10;
				dmgPct += 50;
			}
			if (accPct > 0)
			{
				roll = roll * (100 + accPct) / 100;
				max = max * (1000 + dmgPct) / 1000;
				add(r.effects, "Crystal armour");
			}
		}
		// light (thrown, darts), standard (bows) or heavy (crossbows) ranged defence; older data has one "range" value
		String kind = w.matches(".*(crossbow|ballista).*") ? "heavy_range" : w.matches(".*(dart|knife|blowpipe|thrownaxe|chinchompa|atlatl).*")
			? "light_range" : "standard_range";
		Integer rd = m.defence.get(kind) != null ? m.defence.get(kind) : m.defence.get("range");
		long defRoll = (long) ((m.defenceLevel != null ? m.defenceLevel : 1) + 9) * ((rd != null ? rd : 0) + 64);
		r.accuracy = hitChance(roll, defRoll);
		r.maxHit = max;
		int sp = s.speed > 0 ? s.speed : 5;
		r.speed = "rapid".equals(stance) ? sp - 1 : sp;
		r.dps = r.accuracy * max / 2.0 / (r.speed * 0.6);
		r.how = "Ranged, " + stance;
		return r;
	}

	static Result magic(Setup s, GameData.Monster m, Account a)
	{
		Result r = new Result();
		Object[] pr = prayer("Magic", a);
		add(r.effects, (String) pr[2]);
		int lvl = boosted("Magic", a, r.effects);
		String w = weapon(s);
		int base;
		boolean powered = true;
		boolean shadow = w.startsWith("tumeken's shadow");
		if (shadow)
		{
			base = lvl / 3 + 1;
		}
		else if (w.startsWith("sanguinesti staff"))
		{
			base = lvl / 3 - 1;
		}
		else if (w.startsWith("trident of the swamp"))
		{
			base = lvl / 3 - 2;
		}
		else if (w.startsWith("trident of the seas"))
		{
			base = lvl / 3 - 5;
		}
		else
		{
			powered = false;
			if (s.spell == null || s.spell.damage == null)
			{
				return null;
			}
			base = s.spell.damage;
		}
		int eff = lvl * (int) pr[0] / 100 + 9;
		if (count(s, "(elite )?void knight (top|robe|gloves)|(elite )?void (top|robe)|void mage helm.*") >= 4)
		{
			eff = eff * 145 / 100;
			add(r.effects, "Void magic");
		}
		int attBonus = s.attackBonus;
		double dmgPct = s.magicDamage;
		if (shadow)
		{
			attBonus *= 3;
			dmgPct = Math.min(100, dmgPct * 3);
			add(r.effects, "Tumeken's shadow (×3 magic bonuses)");
		}
		dmgPct += (int) pr[1];
		long roll = (long) eff * (attBonus + 64);
		boolean undead = is(m, "undead");
		if (undead && wears(s, "salve amulet.*\\(ei\\).*"))
		{
			roll = roll * 6 / 5;
			dmgPct += 20;
			add(r.effects, "Salve amulet (ei)");
		}
		else if (undead && wears(s, "salve amulet.*\\(i\\).*"))
		{
			roll = roll * 23 / 20;
			dmgPct += 15;
			add(r.effects, "Salve amulet (i)");
		}
		else if (s.onTask && wears(s, "(slayer helmet|black mask).*\\(i\\).*"))
		{
			roll = roll * 23 / 20;
			dmgPct += 15;
			add(r.effects, "Slayer helmet (i) (on task)");
		}
		int max = (int) Math.floor(base * (1 + dmgPct / 100.0));
		String element = powered ? null : s.spell.element;
		if (element != null && m.weakness != null && m.weaknessPct != null && element.equalsIgnoreCase(m.weakness))
		{
			// elemental weakness: adds that share of the spell's base hit, and to accuracy
			max += base * m.weaknessPct / 100;
			roll = roll * (100 + m.weaknessPct) / 100;
			add(r.effects, m.weakness + " weakness +" + m.weaknessPct + "%");
		}
		long defRoll = (long) ((m.magicLevel != null ? m.magicLevel : 1) + 9) * (def(m, "magic") + 64);
		r.accuracy = hitChance(roll, defRoll);
		r.maxHit = Math.max(0, max);
		r.speed = powered ? 4 : 5;
		r.dps = r.accuracy * r.maxHit / 2.0 / (r.speed * 0.6);
		r.how = powered ? cap(w) : s.spell.name;
		return r;
	}

	private static String cap(String s)
	{
		return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
	}
}
