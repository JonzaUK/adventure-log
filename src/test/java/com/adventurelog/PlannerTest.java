package com.adventurelog;

import com.adventurelog.data.DataLoader;
import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.Planner;
import com.adventurelog.plan.Route;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.FileReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PlannerTest
{
	static GameData data;
	static Planner planner;
	static ToLongFunction<String> price;

	@BeforeClass
	public static void load() throws Exception
	{
		data = DataLoader.load(new Gson());
		planner = new Planner(data);
		price = n -> data.prices.containsKey(n) ? data.prices.get(n).price : -1;
	}

	/** The Java port must give the same quest order and skill levels as web/planner.js, for every quest. */
	@Test
	public void sameRoutesAsWebPlanner() throws Exception
	{
		JsonObject expected;
		try (Reader r = new FileReader("tests/fixtures/routes_fresh_account.json"))
		{
			expected = new Gson().fromJson(r, JsonObject.class);
		}
		List<String> diffs = new ArrayList<>();
		for (Map.Entry<String, JsonElement> e : expected.entrySet())
		{
			Route r = planner.planQuest(e.getKey(), new Account(), price);
			List<String> got = r.quests.stream().map(q -> q.key).collect(Collectors.toList());
			List<String> want = new ArrayList<>();
			e.getValue().getAsJsonObject().getAsJsonArray("quests").forEach(x -> want.add(x.getAsString()));
			Map<String, Integer> gotSkills = new TreeMap<>();
			r.skills.forEach(s -> gotSkills.put(s.skill, s.level));
			Map<String, Integer> wantSkills = new TreeMap<>();
			e.getValue().getAsJsonObject().getAsJsonObject("skills").entrySet().forEach(s -> wantSkills.put(s.getKey(), s.getValue().getAsInt()));
			if (!got.equals(want) || !gotSkills.equals(wantSkills))
			{
				diffs.add(e.getKey());
			}
		}
		assertTrue("routes differ from planner.js for " + diffs, diffs.isEmpty());
		assertTrue(expected.size() > 200);
	}

	@Test
	public void dragonSlayerIIChain()
	{
		Route r = planner.planQuest("DRAGON_SLAYER_II", new Account(), price);
		List<String> keys = r.quests.stream().map(q -> q.key).collect(Collectors.toList());
		assertTrue(keys.indexOf("LEGENDS_QUEST") < keys.indexOf("DRAGON_SLAYER_II"));
		assertTrue(keys.indexOf("DRAGON_SLAYER_I") < keys.indexOf("DRAGON_SLAYER_II"));
		assertEquals("DRAGON_SLAYER_II", keys.get(keys.size() - 1));
		assertNotNull(r.next);
		assertTrue(r.next.ready);
	}

	@Test
	public void doneQuestImpliesItsPrerequisites()
	{
		Account a = new Account();
		a.done.add("DRAGON_SLAYER_II");
		assertTrue(planner.impliedDone(a).contains("LEGENDS_QUEST"));
		assertTrue(planner.planQuest("DRAGON_SLAYER_II", a, price).todo().isEmpty());
	}

	@Test
	public void boughtItemStillNeedsItsQuestToWear()
	{
		// the Wiki's Monkey Madness I rewards: "Ability to buy and wield the Dragon scimitar"
		assertTrue(planner.wearQuests("Dragon scimitar").contains("MONKEY_MADNESS_I"));
		assertTrue(planner.wearQuests("Rune platebody").contains("DRAGON_SLAYER_I"));
		assertTrue(planner.wearQuests("Ultor ring").contains("DESERT_TREASURE_II"));
		assertTrue(planner.wearQuests("Abyssal whip").isEmpty());
		Route r = planner.planItem("Dragon scimitar", new Account(), price);
		assertTrue(r.quests.stream().anyMatch(q -> q.key.equals("MONKEY_MADNESS_I")));
		Account done = new Account();
		done.done.add("MONKEY_MADNESS_I");
		assertTrue(planner.planItem("Dragon scimitar", done, price).todo().isEmpty());
	}

	@Test
	public void ultorRingNeedsBothBosses()
	{
		Route r = planner.planItem("Ultor ring", new Account(), price);
		assertTrue(r.kills.contains("Vardorvis"));
		assertTrue(r.kills.contains("Duke Sucellus"));
		assertTrue(r.skills.stream().anyMatch(s -> s.skill.equals("Magic") && s.level == 90));
	}

	@Test
	public void herbloreNeedsDruidicRitual()
	{
		Route r = planner.planQuest("SONG_OF_THE_ELVES", new Account(), price);
		assertTrue(r.quests.stream().anyMatch(q -> q.key.equals("DRUIDIC_RITUAL")));
	}
}
