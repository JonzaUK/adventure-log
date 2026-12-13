package com.adventurelog;

import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.Planner;
import com.adventurelog.slayer.SlayerAdvisor;
import java.util.function.ToLongFunction;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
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
}
