package com.adventurelog;

import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.Planner;
import com.adventurelog.slayer.Dps;
import com.adventurelog.slayer.SlayerAdvisor;
import java.util.List;
import java.util.function.ToLongFunction;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class SlayerAdvisorTest
{
	static GameData data;
	static SlayerAdvisor advisor;
	static ToLongFunction<String> price;

	@BeforeClass
	public static void load() throws Exception
	{
		PlannerTest.load();
		data = PlannerTest.data;
		advisor = new SlayerAdvisor(data, new Planner(data));
		price = PlannerTest.price;
	}

	@Test
	public void findsTasksByGameName()
	{
		assertNotNull(advisor.find("ABYSSAL DEMONS"));
		assertNotNull(advisor.find("Abyssal demons"));
	}

	@Test
	public void morytaniaLockedWithoutPriestInPeril()
	{
		GameData.SlayerTask t = advisor.find("Abyssal demons");
		SlayerAdvisor.Advice fresh = advisor.advise(t, new Account(), null, 0, price);
		assertTrue(fresh.places.stream().anyMatch(p -> p.loc.name.contains("Catacombs") && p.access == SlayerAdvisor.Access.OPEN));
		SlayerAdvisor.Place tower = fresh.places.stream().filter(p -> p.loc.name.contains("Slayer Tower")).findFirst().orElse(null);
		assertNotNull(tower);
		assertEquals(SlayerAdvisor.Access.LOCKED, tower.access);

		Account a = new Account();
		a.done.add("PRIEST_IN_PERIL");
		SlayerAdvisor.Advice after = advisor.advise(t, a, null, 0, price);
		assertTrue(after.places.stream().anyMatch(p -> p.loc.name.contains("Slayer Tower") && p.access == SlayerAdvisor.Access.OPEN));
	}

	@Test
	public void gearUsesBankAndBudget()
	{
		GameData.SlayerTask t = advisor.find("Abyssal demons");
		GameData.GearStyle melee = t.styles.stream().filter(s -> s.style.startsWith("Melee")).findFirst().orElse(t.styles.get(0));
		String third = SlayerAdvisorTest.clean(melee.slots.get("weapon").get(2).item);
		Account a = new Account();
		a.owned.put(third, 1);
		SlayerAdvisor.Advice ad = advisor.advise(t, a, melee.style, 0, price);
		SlayerAdvisor.Slot weapon = ad.slots.stream().filter(s -> s.slot.equals("weapon")).findFirst().orElse(null);
		assertNotNull(weapon);
		assertEquals(third, weapon.yours);
		assertEquals(third, weapon.budget); // no budget: keep what you own
		assertEquals(0, ad.budgetSpent);

		SlayerAdvisor.Advice rich = advisor.advise(t, a, melee.style, 5_000_000_000L, price);
		assertTrue(rich.budgetSpent > 0);
		assertFalse(rich.slots.isEmpty());
	}

	@Test
	public void weakestStyleUsesDefenceRolls()
	{
		GameData.Monster m = new GameData.Monster();
		m.defenceLevel = 100;
		m.magicLevel = 1;
		m.defence = new java.util.HashMap<>();
		m.defence.put("stab", 50);
		m.defence.put("slash", 50);
		m.defence.put("crush", 50);
		m.defence.put("magic", 50);
		m.defence.put("standard_range", 50);
		SlayerAdvisor.Advice ad = new SlayerAdvisor.Advice();
		assertNotNull(ad);
		assertEquals("Magic", weakest(m));
	}

	static String weakest(GameData.Monster m)
	{
		GameData.SlayerTask t = new GameData.SlayerTask();
		t.name = "x";
		t.monsters = java.util.Collections.singletonList(m);
		m.combat = 1;
		m.name = "x";
		return advisor.advise(t, new Account(), null, 0, price).weakestStyle;
	}

	static String clean(String s)
	{
		int h = s.indexOf('#');
		return h >= 0 ? s.substring(0, h) : s;
	}

	@Test
	public void suggestsSpellForElementalWeakness()
	{
		GameData.Monster m = new GameData.Monster();
		m.name = "x";
		m.combat = 1;
		m.weakness = "Fire";
		m.defence = new java.util.HashMap<>();
		GameData.SlayerTask t = new GameData.SlayerTask();
		t.name = "x";
		t.monsters = java.util.Collections.singletonList(m);
		Account a = new Account();
		a.levels.put("Magic", 80);
		String spell = advisor.advise(t, a, null, 0, price).weaknessSpell;
		assertTrue(spell, spell.startsWith("Fire Wave") && spell.contains("Fire Surge at 95"));
	}

	@Test
	public void buildsAddUpBonuses()
	{
		GameData.SlayerTask t = advisor.find("Abyssal demons");
		GameData.GearStyle melee = t.styles.stream().filter(s -> s.style.startsWith("Melee")).findFirst().orElse(t.styles.get(0));
		SlayerAdvisor.Advice best = advisor.advise(t, new Account(), melee.style, 0, price);
		SlayerAdvisor.Build b = best.builds.stream().filter(x -> x.name.equals("Best")).findFirst().orElse(null);
		assertNotNull(b);
		assertTrue(b.known > 5);
		assertTrue(b.strength > 50);
	}

	@Test
	public void meleeDpsMatchesHandWorkedExample()
	{
		// 99 Attack and Strength, whip alone, aggressive, no boosts, against an abyssal demon (Defence 135, +20 slash)
		GameData.Monster m = new GameData.Monster();
		m.defenceLevel = 135;
		m.defence = new java.util.HashMap<>();
		m.defence.put("slash", 20);
		Account a = new Account();
		a.levels.put("Attack", 99);
		a.levels.put("Strength", 99);
		a.dpsPrayers = false;
		a.dpsPotions = false;
		SlayerAdvisor.Build b = new SlayerAdvisor.Build();
		b.attack = 82;
		b.attackType = "Slash";
		b.strength = 82;
		b.speed = 4;
		Dps.Result r = Dps.of("Melee", java.util.Collections.singletonList("Abyssal whip"), m, a, b, null);
		assertEquals(25, r.maxHit);
		assertEquals(0.6128, r.accuracy, 0.001);
		assertEquals(3.19, r.dps, 0.01);
		// a Slayer helmet on task: 7/6 to accuracy and max hit
		Dps.Result helm = Dps.of("Melee", java.util.Arrays.asList("Abyssal whip", "Slayer helmet (i)"), m, a, b, null);
		assertEquals(29, helm.maxHit);
		assertTrue(helm.dps > r.dps);
	}

	@Test
	public void gearYouCannotWearIsSkipped()
	{
		GameData.SlayerTask t = advisor.find("Abyssal demons");
		GameData.GearStyle melee = t.styles.stream().filter(s -> s.style.startsWith("Melee")).findFirst().orElse(t.styles.get(0));
		String weaponName = SlayerAdvisorTest.clean(melee.slots.get("weapon").get(2).item);
		Account a = new Account();
		a.owned.put(weaponName, 1);
		data.wearReqs.put(weaponName, java.util.Collections.singletonMap("Attack", 70));
		try
		{
			a.levels.put("Attack", 60);
			SlayerAdvisor.Slot low = advisor.advise(t, a, melee.style, 0, price).slots.stream().filter(s -> s.slot.equals("weapon")).findFirst().get();
			assertTrue(low.yours == null || !low.yours.equals(weaponName));
			a.levels.put("Attack", 70);
			SlayerAdvisor.Slot ok = advisor.advise(t, a, melee.style, 0, price).slots.stream().filter(s -> s.slot.equals("weapon")).findFirst().get();
			assertEquals(weaponName, ok.yours);
		}
		finally
		{
			data.wearReqs.clear();
		}
	}

	@Test
	public void gearQuestRequirementsComeFromTheWiki()
	{
		assertTrue(data.gear.get("Barrows gloves").quests.contains("RECIPE_FOR_DISASTER_FINALE"));
		Account a = new Account();
		assertTrue(advisor.wearNeeds("Barrows gloves", a).contains("Recipe for Disaster"));
		a.done.add("RECIPE_FOR_DISASTER_FINALE");
		assertTrue(advisor.wearNeeds("Barrows gloves", a).isEmpty());
	}

	/** Upgrades are single swaps into your own set that raise DPS, one per slot, best first. */
	@Test
	public void upgradesRaiseDps()
	{
		GameData.SlayerTask t = advisor.find("Abyssal demons");
		GameData.GearStyle melee = t.styles.stream().filter(s -> s.style.startsWith("Melee")).findFirst().orElse(t.styles.get(0));
		Account a = new Account();
		for (String s : new String[]{"Attack", "Strength", "Defence", "Hitpoints", "Prayer"})
		{
			a.levels.put(s, 80);
		}
		a.owned.put("Abyssal whip", 1);
		a.owned.put("Rune platebody", 1);
		a.bankSeen = true;
		SlayerAdvisor.Advice ad = advisor.advise(t, a, melee.style, 0, price);
		assertTrue(!ad.upgrades.isEmpty());
		java.util.Set<String> slots = new java.util.HashSet<>();
		double last = Double.MAX_VALUE;
		for (SlayerAdvisor.Upgrade u : ad.upgrades)
		{
			assertTrue(u.gain > 0);
			assertTrue("sorted", u.gain <= last + 1e-9);
			last = u.gain;
			assertTrue("one wearable pick per slot", !u.needs.isEmpty() || slots.add(u.slot));
		}
	}

	/** Slayer points: bonus tasks count, owned rewards are marked, and extensions for kept tasks come first. */
	@Test
	public void slayerPointsPlan()
	{
		int[] duradel = data.pointsPerTask.get("Duradel");
		assertEquals(15, duradel[0]);
		assertEquals(15 * 9 + 75, SlayerAdvisor.pointsFor(duradel, 0, 10));
		Account a = ShowcaseTest.sample(data, new Planner(data));
		a.slayerPoints = 120;
		a.slayerStreak = 8;
		a.slayerRewardsKnown = true;
		a.slayerUnlocks.add("Gargoyle Smasher");
		SlayerAdvisor.PointsPlan p = advisor.pointsPlan("Duradel", a, price);
		assertTrue(p.perTask > 15 && p.perTask < 30);
		SlayerAdvisor.PointsPick garg = p.picks.stream().filter(x -> x.reward.name.equals("Gargoyle Smasher")).findFirst().get();
		assertEquals(Boolean.TRUE, garg.owned);
		p.picks.forEach(x -> System.out.println("points: " + x.reward.kind + " " + x.reward.name + " " + x.reward.cost + " owned=" + x.owned + " tasks=" + x.tasks + " " + x.task + " " + x.why));
		// extensions first; a recommended one is never listed after one that isn't
		assertEquals("extend", p.picks.get(0).reward.kind);
		boolean seenOther = false;
		for (SlayerAdvisor.PointsPick x : p.picks)
		{
			if ("extend".equals(x.reward.kind))
			{
				assertTrue(!(x.recommended && seenOther));
				seenOther |= !x.recommended;
			}
		}
		// 120 points and a streak of 8: a 200-point reward needs 80 more, which is 15 (9th) + 75 (10th): two tasks
		SlayerAdvisor.PointsPick boss = p.picks.stream().filter(x -> x.reward.name.equals("Like a Boss")).findFirst().get();
		assertEquals(2, boss.tasks);
	}

	/** A budget is spent one upgrade at a time, most DPS per coin first, and never goes over. */
	@Test
	public void budgetPlanStaysWithinBudget()
	{
		GameData.SlayerTask t = advisor.find("Abyssal demons");
		Account a = ShowcaseTest.sample(data, new Planner(data));
		long budget = 20_000_000L;
		SlayerAdvisor.SpendPlan p = advisor.spend(t, a, budget, price);
		p.picks.forEach(x -> System.out.println("spend: " + x.style + " " + x.upgrade.item + " " + x.upgrade.price + " " + Math.round(x.before * 100) / 100.0 + " -> " + Math.round(x.after * 100) / 100.0));
		assertTrue(!p.picks.isEmpty());
		assertTrue(p.spent <= budget);
		long sum = 0;
		java.util.Set<String> bought = new java.util.HashSet<>();
		for (SlayerAdvisor.SpendPick x : p.picks)
		{
			assertTrue(x.after > x.before);
			assertTrue("bought once", bought.add(x.upgrade.item));
			sum += x.upgrade.price;
		}
		assertEquals(p.spent, sum);
		a.ironman = true;
		assertTrue(advisor.spend(t, a, budget, price).picks.isEmpty());
	}

	/** For an ironman nothing is bought: the budget set is their own, and upgrades come from drops, recipes or quests. */
	@Test
	public void ironmanGearIsSelfMade()
	{
		GameData.SlayerTask t = advisor.find("Abyssal demons");
		GameData.GearStyle melee = t.styles.stream().filter(s -> s.style.startsWith("Melee")).findFirst().orElse(t.styles.get(0));
		Account a = new Account();
		for (String s : new String[]{"Attack", "Strength", "Defence", "Hitpoints", "Prayer"})
		{
			a.levels.put(s, 80);
		}
		a.owned.put("Abyssal whip", 1);
		a.bankSeen = true;
		a.ironman = true;
		SlayerAdvisor.Advice ad = advisor.advise(t, a, melee.style, 100_000_000, price);
		assertEquals(0, ad.budgetSpent);
		for (SlayerAdvisor.Upgrade u : ad.upgrades)
		{
			assertTrue(u.item, u.owned || u.price < 0 && (u.source != null || u.fromQuest != null));
		}
	}

	@Test
	public void bossesHaveGearAndDps()
	{
		GameData.SlayerTask v = advisor.asTask(data.bosses.get("Vorkath"));
		assertTrue(!v.monsters.isEmpty() && !v.styles.isEmpty());
		assertTrue(v.page.endsWith("/Strategies"));
		Account a = new Account();
		for (String s : new String[]{"Attack", "Strength", "Defence", "Hitpoints", "Ranged", "Magic", "Prayer"})
		{
			a.levels.put(s, 90);
		}
		a.owned.put("Slayer helmet (i)", 1);
		a.bankSeen = true;
		SlayerAdvisor.Advice ad = advisor.advise(v, a, null, 10_000_000L, price);
		assertTrue(ad.builds.stream().anyMatch(b -> b.dps != null && b.dps.dps > 0));
		// off task: the Slayer helmet's bonus is never counted
		ad.builds.stream().filter(b -> b.dps != null).forEach(b -> assertTrue(b.dps.effects.stream().noneMatch(e -> e.contains("Slayer helmet"))));
		// strategy kept on a parent page
		assertEquals("Barrows/Strategies", advisor.asTask(data.bosses.get("Dharok the Wretched")).page);
		// most bosses can be advised on
		long withGear = data.bosses.values().stream().filter(b -> !b.monsters.isEmpty() && !b.styles.isEmpty()).count();
		assertTrue(withGear + " bosses with gear", withGear >= 60);
	}

	@Test
	public void blockAndSkipAdvice()
	{
		Account a = ShowcaseTest.sample(data, new Planner(data));
		long t0 = System.nanoTime();
		List<SlayerAdvisor.BlockRow> rows = advisor.blockAdvice("Duradel", a, price, 6);
		System.out.println("Duradel advice in " + (System.nanoTime() - t0) / 1_000_000 + " ms");
		rows.stream().limit(14).forEach(r -> System.out.println("  " + r.verdict + " " + r.task + " w" + r.weight + " "
			+ Math.round(r.chance * 1000) / 10.0 + "% " + (r.xpHour == null ? "?" : Math.round(r.xpHour)) + " xp/h " + (r.why == null ? "" : r.why)));
		long rated = rows.stream().filter(r -> r.assignable && r.xpHour != null).count();
		assertEquals(Math.min(6, rated), rows.stream().filter(r -> "block".equals(r.verdict)).count());
		assertTrue("some tasks get a speed", rated > 0);
		// blocked tasks are slower (for how often they come up) than any task kept
		double worstKept = rows.stream().filter(r -> r.verdict == null && r.assignable && r.xpHour != null).mapToDouble(r -> r.xpHour / r.chance).min().orElse(Double.MAX_VALUE);
		rows.stream().filter(r -> "block".equals(r.verdict)).forEach(r -> assertTrue(r.task, r.xpHour / r.chance <= worstKept));
		assertEquals(1.0, rows.stream().mapToDouble(r -> r.chance).sum(), 1e-9);
		// a task that needs an unlock you don't have is never "given", so never blocked; the sample has Seeing Red
		rows.stream().filter(r -> data.weights.get("Duradel").get(r.task).unlock != null
			&& !a.slayerUnlocks.stream().anyMatch(u -> u.equalsIgnoreCase(data.weights.get("Duradel").get(r.task).unlock)))
			.forEach(r -> assertFalse(r.task, r.assignable));
	}

	@Test
	public void twoHandedBestHasNoShieldAndChainMaceSmashes()
	{
		GameData.SlayerTask t = advisor.asTask(data.bosses.get("Mad Angel"));
		Account a = new Account();
		for (String sk : new String[]{"Attack", "Strength", "Defence", "Hitpoints", "Ranged", "Magic", "Prayer"})
		{
			a.levels.put(sk, 99);
		}
		a.levels.put("Slayer", 99);
		a.bankSeen = true;
		for (String it : new String[]{"Granite hammer", "Avernic defender", "Serpentine helm", "Oathplate chest", "Oathplate legs",
			"Fire cape", "Amulet of rancour", "Ferocious gloves", "Climbing boots", "Echo boots", "Berserker ring (i)"})
		{
			a.owned.put(it, 1);
		}
		SlayerAdvisor.Advice ad = advisor.advise(t, a, "Melee", 10_000_000L, price);
		SlayerAdvisor.Slot w = ad.slots.stream().filter(x -> "weapon".equals(x.slot)).findFirst().get();
		SlayerAdvisor.Slot sh = ad.slots.stream().filter(x -> "shield".equals(x.slot)).findFirst().get();
		assertEquals("Obligator", w.bis);
		assertNull("no shield beside a two-handed weapon", sh.bis);
		assertEquals("Avernic defender", sh.yours);
		// owned gear that beats the Wiki's listed pick is used, even when the list doesn't name it
		assertEquals("Echo boots", ad.slots.stream().filter(x -> "feet".equals(x.slot)).findFirst().get().yours);
		SlayerAdvisor.Build yours = ad.builds.get(0), best = ad.builds.get(2);
		assertEquals(3, best.speed);
		System.out.println("MADANGEL yours " + yours.dps.dps + " best " + best.dps.dps);
		assertTrue(best.dps.dps > yours.dps.dps);
	}

	@Test
	public void taskIsPlannedForItsOwnMonster()
	{
		// the Wiki lists Kolodion first among the monsters that count for black demons
		assertEquals("Black demon", advisor.mainMonster(data.tasks.get("Black demons")).name);
		for (GameData.SlayerTask t : data.tasks.values())
		{
			GameData.Monster m = advisor.mainMonster(t);
			if (m != null && t.monsters.stream().anyMatch(x -> x.name != null && t.name.toLowerCase(java.util.Locale.ROOT).startsWith(x.name.toLowerCase(java.util.Locale.ROOT))))
			{
				assertTrue(t.name + " -> " + m.name, t.name.toLowerCase(java.util.Locale.ROOT).startsWith(m.name.toLowerCase(java.util.Locale.ROOT)));
			}
		}
	}
}
