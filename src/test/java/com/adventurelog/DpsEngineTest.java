package com.adventurelog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.adventurelog.data.GameData;
import com.adventurelog.dps.DpsEngine;
import com.adventurelog.plan.Account;
import java.util.Arrays;
import java.util.HashMap;
import org.junit.Test;

/** Worked examples, each done by hand from the Wiki's formulas. */
public class DpsEngineTest
{
	private static GameData.Monster monster(int defLevel, int magicLevel, String key, int def, String... attrs)
	{
		GameData.Monster m = new GameData.Monster();
		m.defenceLevel = defLevel;
		m.magicLevel = magicLevel;
		m.defence = new HashMap<>();
		m.defence.put(key, def);
		m.attributes = Arrays.asList(attrs);
		m.hp = 150;
		return m;
	}

	private static Account maxed()
	{
		Account a = new Account();
		for (String s : new String[]{"Attack", "Strength", "Defence", "Ranged", "Magic", "Prayer", "Hitpoints"})
		{
			a.levels.put(s, 99);
		}
		a.done.add("KINGS_RANSOM");
		a.rigour = true;
		a.augury = true;
		return a;
	}

	private static DpsEngine.Setup setup(String family, int att, int str, int speed, String... items)
	{
		DpsEngine.Setup s = new DpsEngine.Setup();
		s.family = family;
		s.attackBonus = att;
		s.strengthBonus = str;
		s.speed = speed;
		s.items.addAll(Arrays.asList(items));
		return s;
	}

	@Test
	public void pietyAndSuperCombat()
	{
		// Strength 99 + 5 + 14 = 118; x1.23 Piety = 145; +3 aggressive +8 = 156.
		// Whip +82 strength: (156 * 146 + 320) / 640 = 36.
		DpsEngine.Result r = DpsEngine.calc(setup("Melee", 82, 82, 4, "Abyssal whip"), monster(135, 1, "slash", 20), maxed());
		assertEquals(36, r.maxHit);
		assertTrue(r.effects.contains("Piety"));
		assertTrue(r.effects.contains("Super combat potion"));
	}

	@Test
	public void pietyNeedsKingsRansom()
	{
		Account a = maxed();
		a.done.clear();
		DpsEngine.Result r = DpsEngine.calc(setup("Melee", 82, 82, 4, "Abyssal whip"), monster(135, 1, "slash", 20), a);
		// 118 x1.15 (Ultimate Strength) = 135; +11 = 146: (146 * 146 + 320) / 640 = 33
		assertEquals(33, r.maxHit);
	}

	@Test
	public void slayerHelmetAfterPrayer()
	{
		// 36 x 7/6 = 42 on task
		DpsEngine.Result r = DpsEngine.calc(setup("Melee", 82, 82, 4, "Abyssal whip", "Slayer helmet (i)"), monster(135, 1, "slash", 20), maxed());
		assertEquals(42, r.maxHit);
	}

	@Test
	public void twistedBowScalesWithTargetMagic()
	{
		Account a = maxed();
		a.dpsPrayers = false;
		a.dpsPotions = false;
		// Ranged 99, rapid: 99 + 8 = 107. +20 ranged strength (dragon arrows alone, say):
		// floor(0.5 + 107 * 84 / 640) = 14; at target magic 250 the bow gives 215% damage: 14 * 215 / 100 = 30.
		DpsEngine.Result high = DpsEngine.calc(setup("Ranged", 70, 20, 5, "Twisted bow"), monster(100, 250, "standard_range", 0), a);
		assertEquals(30, high.maxHit);
		assertTrue(high.effects.stream().anyMatch(e -> e.contains("140% accuracy, 215% damage")));
		DpsEngine.Result low = DpsEngine.calc(setup("Ranged", 70, 20, 5, "Twisted bow"), monster(100, 1, "standard_range", 0), a);
		assertTrue(low.dps < high.dps);
		assertTrue(low.effects.stream().anyMatch(e -> e.contains("39% accuracy, 53% damage")));
	}

	@Test
	public void shadowTriplesMagicBonuses()
	{
		Account a = maxed();
		a.dpsPrayers = false;
		a.dpsPotions = false;
		// Magic 99: base 99 / 3 + 1 = 34; +10% magic damage tripled to 30%: floor(34 * 1.3) = 44
		DpsEngine.Setup s = setup("Magic", 30, 0, 5, "Tumeken's shadow");
		s.magicDamage = 10;
		DpsEngine.Result r = DpsEngine.calc(s, monster(100, 100, "magic", 0), a);
		assertEquals(44, r.maxHit);
		assertEquals(4, r.speed);
	}

	@Test
	public void elementalWeaknessAddsToTheSpell()
	{
		Account a = maxed();
		a.dpsPrayers = false;
		a.dpsPotions = false;
		GameData.Spell bolt = new GameData.Spell();
		bolt.name = "Fire Bolt";
		bolt.element = "Fire";
		bolt.level = 35;
		bolt.damage = 12;
		DpsEngine.Setup s = setup("Magic", 10, 0, 5, "Staff of fire");
		s.spell = bolt;
		GameData.Monster m = monster(50, 50, "magic", 0);
		m.weakness = "Fire";
		m.weaknessPct = 50;
		// 12 + 12 x 50% = 18
		assertEquals(18, DpsEngine.calc(s, m, a).maxHit);
	}

	@Test
	public void dragonHunterLanceOnlyAgainstDragons()
	{
		Account a = maxed();
		a.dpsPrayers = false;
		a.dpsPotions = false;
		// 99 +3 +8 = 110; lance +70 str: (110 * 134 + 320) / 640 = 23; vs a dragon x1.2 = 27
		DpsEngine.Setup s = setup("Melee", 85, 70, 4, "Dragon hunter lance");
		s.attackType = "stab";
		assertEquals(27, DpsEngine.calc(s, monster(100, 1, "stab", 0, "dragon"), a).maxHit);
		assertEquals(23, DpsEngine.calc(s, monster(100, 1, "stab", 0), a).maxHit);
	}
}
