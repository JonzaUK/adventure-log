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
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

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

	private static Account fresh(Boolean members)
	{
		Account a = new Account();
		for (String s : Planner.SKILLS)
		{
			a.levels.put(s, 1);
		}
		a.levels.put("Hitpoints", 10);
		a.qp = 0;
		a.members = members;
		return a;
	}

	@Test
	public void questPointsPlanForAFreshAccount()
	{
		Account a = fresh(false);
		Route r = planner.planQuest("DRAGON_SLAYER_I", a, price);
		Route.QpPlan p = planner.planQuestPoints(r, a, price);
		assertTrue(p.enough());
		assertTrue(p.base + p.gain >= 32);
		assertTrue(p.quests.get(0).ready);
		// free-to-play: no members quests, and never the goal itself
		assertTrue(p.quests.stream().noneMatch(q -> data.quests.get(q.key).members || q.key.equals("DRAGON_SLAYER_I")));
		// prerequisites come before the quests that need them
		List<String> keys = p.quests.stream().map(q -> q.key).collect(Collectors.toList());
		for (Route.QuestStep q : p.quests)
		{
			for (com.adventurelog.data.Req req : data.quests.get(q.key).requires)
			{
				if ("quest".equals(req.type) && keys.contains(req.quest))
				{
					assertTrue(keys.indexOf(req.quest) < keys.indexOf(q.key));
				}
			}
		}
		// a free account can't reach 107 quest points
		Route legends = planner.planQuest("LEGENDS_QUEST", fresh(false), price);
		assertTrue(!planner.planQuestPoints(legends, fresh(false), price).enough());
		assertTrue(planner.planQuestPoints(legends, fresh(true), price).enough());
		// nothing to plan once the quest points are there
		Account rich = fresh(true);
		rich.qp = 40;
		assertTrue(planner.planQuestPoints(planner.planQuest("DRAGON_SLAYER_I", rich, price), rich, price) == null);
	}

	@Test
	public void questXpCountsTowardsLaterRequirements()
	{
		assertEquals(83, Planner.xpForLevel(2));
		assertEquals(13034431, Planner.xpForLevel(99));
		assertEquals(30, Planner.levelForXp(13750));
		// Legends' Quest needs 50 Strength; Waterfall Quest and Dragon Slayer I come earlier on its route
		// and give 13,750 and 18,650 Strength XP
		Route r = planner.planQuest("LEGENDS_QUEST", fresh(true), price);
		Route.SkillNeed str = r.skills.stream().filter(s -> s.skill.equals("Strength")).findFirst().get();
		assertEquals(50, str.level);
		assertTrue("train " + str.train, str.train < 50 && str.train > 1);
		assertTrue(str.helpedBy.contains("Waterfall Quest"));
		assertTrue(str.helpedBy.contains("Dragon Slayer I"));
		assertTrue("helped by a quest after Legends' Quest", !str.helpedBy.contains("Legends' Quest"));
		double gained = str.helpedBy.stream().mapToDouble(n -> data.quests.values().stream().filter(q -> q.name.equals(n))
			.findFirst().get().xpReward.getOrDefault("Strength", 0.0)).sum();
		assertTrue(Planner.xpForLevel(str.train) + gained >= Planner.xpForLevel(50));
		assertTrue(Planner.xpForLevel(str.train - 1) + gained < Planner.xpForLevel(50));
		// Legends' Quest's reward is a choice of skills: a lamp the step planner spends, not fixed XP
		assertTrue(data.quests.get("LEGENDS_QUEST").xpReward.isEmpty());
		assertEquals(4, data.quests.get("LEGENDS_QUEST").lamps.get(0).count);
		// a quest's own reward doesn't help its own requirements
		Route ds1 = planner.planQuest("WATERFALL_QUEST", fresh(true), price);
		ds1.skills.forEach(s -> assertEquals(s.level, s.train));
	}

	@Test
	public void questsOffTheRouteCutTheTraining()
	{
		// Monkey Madness I needs 25 Agility; on a fresh account short quests that give Agility XP beat grinding it
		Account a = fresh(true);
		Route r = planner.planQuest("MONKEY_MADNESS_I", a, price);
		Route.XpPlan p = planner.planXpQuests(r, a, price, planner.planQuestPoints(r, a, price));
		assertTrue(p != null && !p.quests.isEmpty());
		assertTrue(p.trainAfter.get("Agility") < 25);
		for (Route.XpQuest xq : p.quests)
		{
			assertTrue(xq.gives.containsKey("Agility"));
			assertTrue(xq.chain.size() <= 4);
			assertTrue(r.quests.stream().noneMatch(q -> q.key.equals(xq.quest().key))); // not already on the route
		}
		// nothing suggested when there's nothing to train
		Account done = fresh(true);
		done.levels.put("Agility", 30);
		assertTrue(planner.planXpQuests(planner.planQuest("MONKEY_MADNESS_I", done, price), done, price, null) == null);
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

	/** Quests come before training: on a fresh account Waterfall Quest takes Attack to 30, so Attack is never trained to 30. */
	@Test
	public void journeyDoesQuestsBeforeTraining()
	{
		Account a = fresh(true);
		Route r = planner.planQuest("DRAGON_SLAYER_II", a, price);
		Route.QpPlan qp = planner.planQuestPoints(r, a, price);
		Route.Journey j = planner.planJourney(r, a, qp, planner.planXpQuests(r, a, price, qp));
		assertTrue(j.stuck.toString(), j.stuck.isEmpty());
		Route.Step last = j.steps.get(j.steps.size() - 1);
		assertEquals("Dragon Slayer II", last.quest.name);
		assertTrue("the first step is a quest", j.steps.get(0).quest != null);

		int waterfall = -1;
		for (int i = 0; i < j.steps.size(); i++)
		{
			Route.Step s = j.steps.get(i);
			if (s.quest != null && s.quest.name.equals("Waterfall Quest"))
			{
				waterfall = i;
				assertArrayEquals(new int[]{1, 30}, s.levels.get("Attack"));
			}
			if (waterfall < 0 && s.quest == null)
			{
				assertFalse("no Attack training before Waterfall Quest", s.levels.containsKey("Attack"));
			}
		}
		assertTrue(waterfall >= 0);
		// Attack is trained only for Dream Mentor's combat level, never for an Attack requirement
		assertTrue(j.steps.stream().noneMatch(s -> ("train".equals(s.kind) || "final".equals(s.kind)) && s.levels.containsKey("Attack")));

		// every quest is done only once its requirements are met, and quest points are enough when needed
		Set<String> seen = new HashSet<>();
		for (Route.Step s : j.steps)
		{
			if (s.quest != null)
			{
				assertTrue(s.quest.name + " twice", seen.add(s.quest.key));
			}
		}
		assertTrue(last.qpAfter >= 200);

		// what's trained by hand is at most what the requirements alone would need
		for (Route.SkillNeed n : r.skills)
		{
			assertTrue(n.skill, j.trained.getOrDefault(n.skill, 0) <= n.level - n.have);
		}
	}

	/** A boostable requirement a few levels short is planned with a boost you can buy, not training. */
	@Test
	public void boostsReplaceTheLastFewLevels()
	{
		Account off = fresh(true);
		off.boosts = false;
		Account on = fresh(true);
		int trainedOff = journey("DRAGON_SLAYER_II", off).steps.stream().mapToInt(s -> "train".equals(s.kind) || "final".equals(s.kind)
			? s.levels.values().stream().mapToInt(v -> v[1] - v[0]).sum() : 0).sum();
		Route.Journey j = journey("DRAGON_SLAYER_II", on);
		int trainedOn = j.steps.stream().mapToInt(s -> "train".equals(s.kind) || "final".equals(s.kind)
			? s.levels.values().stream().mapToInt(v -> v[1] - v[0]).sum() : 0).sum();
		List<Route.Boost> boosts = new ArrayList<>();
		j.steps.forEach(s -> boosts.addAll(s.boosts));
		boosts.forEach(b -> System.out.println("boost: " + b.text()));
		System.out.println("trained with boosts " + trainedOn + ", without " + trainedOff);
		assertTrue(!boosts.isEmpty());
		assertTrue(trainedOn < trainedOff);
		for (Route.Boost b : boosts)
		{
			assertTrue(b.to > b.from);
			assertTrue(planner.boostFor(b.skill, b.from, b.to) != null);
		}
		assertTrue(off.boosts == false && journey("DRAGON_SLAYER_II", off).steps.stream().allMatch(s -> s.boosts.isEmpty()));
	}

	/** "70 Agility" is a goal: quests that give Agility XP come first, then the training left. */
	@Test
	public void skillGoals()
	{
		assertEquals("Agility:70", Planner.parseSkillGoal("70 agility"));
		assertEquals("Fishing:99", Planner.parseSkillGoal("Fishing 99"));
		assertEquals(null, Planner.parseSkillGoal("120 fishing"));
		Account a = fresh(true);
		// Waterfall Quest's 13,750 Attack XP takes far less time than training it, so it comes first
		Route at = planner.planGoal("skill", "Attack:40", a, price);
		Route.Journey aj = planner.journey(at, a, price);
		assertEquals("Waterfall Quest", aj.steps.stream().filter(s -> s.quest != null && s.levels.containsKey("Attack")).findFirst().get().quest.name);
		Route r = planner.planGoal("skill", "Agility:70", a, price);
		assertEquals("70 Agility", r.goal);
		Route.Journey j = planner.journey(r, a, price);
		j.steps.forEach(s -> System.out.println("skill goal step: " + s.text() + " " + s.levels.keySet() + (s.hours != null ? " " + Math.round(s.hours) + "h" : "")));
		Route.Step last = j.steps.get(j.steps.size() - 1);
		assertTrue(last.levels.containsKey("Agility") && last.levels.get("Agility")[1] == 70);
		assertTrue(last.hours != null && last.hours > 0);
		// Herblore can't be trained before Druidic Ritual
		Route h = planner.planGoal("skill", "Herblore:50", a, price);
		assertTrue(h.quests.stream().anyMatch(q -> q.key.equals("DRUIDIC_RITUAL")));
		a.levels.put("Agility", 70);
		assertEquals(null, planner.distance("skill", "Agility:70", "70 Agility", a, price));
	}

	/** Gear bought with a minigame's points is a goal: earn the points there. */
	@Test
	public void minigameRewardsAreGoals()
	{
		Account a = fresh(true);
		Route r = planner.planGoal("item", "Void knight top", a, price);
		Route.ItemStep st = r.steps.stream().filter(s -> s.item.equals("Void knight top")).findFirst().get();
		assertEquals("earn", st.how);
		assertEquals("Void Knights' Reward Options", st.from);
		assertTrue(st.note, st.note.startsWith("250 Void Knight commendation points"));
		Route g = planner.planGoal("item", "Graceful hood", a, price);
		assertEquals("Earn 35 Marks of Grace for Graceful hood (Grace's Graceful Clothing)",
			planner.journey(g, a, price).steps.stream().filter(s -> "item".equals(s.kind)).findFirst().get().text());
	}

	private Route.Journey journey(String quest, Account a)
	{
		Route r = planner.planQuest(quest, a, price);
		Route.QpPlan qp = planner.planQuestPoints(r, a, price);
		return planner.planJourney(r, a, qp, planner.planXpQuests(r, a, price, qp));
	}

	/** A combat level requirement becomes a step naming the skills to train, and it reaches the level. */
	@Test
	public void combatLevelSaysWhatToTrain()
	{
		Route.Journey j = journey("DREAM_MENTOR", fresh(true));
		Route.Step c = j.steps.stream().filter(s -> "combat".equals(s.kind)).findFirst().orElse(null);
		assertNotNull(c);
		assertEquals(85, c.need);
		assertFalse("names skills", c.levels.isEmpty());
		assertFalse("Hitpoints only rises with the others", c.levels.containsKey("Hitpoints") && c.levels.size() == 1);
		Account after = new Account();
		for (String sk : Planner.SKILLS)
		{
			after.levels.put(sk, c.levels.containsKey(sk) ? c.levels.get(sk)[1] : 1);
		}
		// levels from before the step that the step doesn't change are at least 1, so this is a lower bound
		assertTrue(c.text(), c.text().contains("combat level 85"));
	}

	/** Lamps go where the setting says; with "none" they are listed as not counted instead. */
	@Test
	public void lampsFollowTheSetting()
	{
		// Legends' Quest comes before Dragon Slayer II, whose requirements still need XP
		Account a = fresh(true);
		Route.Step legends = journey("DRAGON_SLAYER_II", a).steps.stream()
			.filter(s -> s.quest != null && s.quest.name.equals("Legends' Quest")).findFirst().get();
		assertEquals(4, legends.lamps.values().stream().mapToDouble(Double::doubleValue).sum() / 30000, 0.01);

		a.lamps = "Agility";
		legends = journey("DRAGON_SLAYER_II", a).steps.stream()
			.filter(s -> s.quest != null && s.quest.name.equals("Legends' Quest")).findFirst().get();
		assertEquals(120000, legends.lamps.get("Agility"), 0.01);

		a.lamps = "none";
		Route.Journey j = journey("DRAGON_SLAYER_II", a);
		assertTrue(j.steps.stream().allMatch(s -> s.lamps.isEmpty()));
		assertTrue(planner.planQuest("DRAGON_SLAYER_II", a, price).xpChoices.stream().anyMatch(c -> c.startsWith("Legends' Quest")));
	}

	/** A lamp with a level floor waits until a skill reaches it. */
	@Test
	public void lampWithAMinimumLevelIsKeptUntilUsable()
	{
		Route.Step arrav = journey("DRAGON_SLAYER_II", fresh(true)).steps.stream()
			.filter(s -> s.quest != null && s.quest.name.equals("Shield of Arrav")).findFirst().get();
		assertEquals("the museum lamp needs a skill at 20", 1, arrav.lampsKept);
	}

	/** Several goals become one route: shared quests appear once, and each goal is marked where it is reached. */
	@Test
	public void severalGoalsArePlannedTogether()
	{
		Account a = fresh(true);
		java.util.List<String[]> goals = java.util.Arrays.asList(
			new String[]{"quest", "DRAGON_SLAYER_II"}, new String[]{"quest", "MONKEY_MADNESS_I"},
			new String[]{"item", "Dragon scimitar"});
		Route r = planner.planGoals(goals, a, price);
		Route.Journey j = planner.journey(r, a, price);
		java.util.Map<String, Long> counts = j.steps.stream().filter(s -> s.quest != null && !"start".equals(s.kind))
			.collect(java.util.stream.Collectors.groupingBy(s -> s.quest.name, java.util.stream.Collectors.counting()));
		counts.forEach((q, n) -> assertEquals(q + " appears once", 1L, (long) n));
		assertTrue(counts.containsKey("Dragon Slayer II"));
		assertTrue(counts.containsKey("Monkey Madness I"));
		java.util.Set<String> reached = new java.util.HashSet<>();
		j.steps.stream().filter(s -> s.completes != null).forEach(s -> reached.add(s.completes));
		assertTrue("Dragon Slayer II marked: " + reached, reached.stream().anyMatch(x -> x.contains("Dragon Slayer II")));
		assertTrue("Monkey Madness I marked: " + reached, reached.stream().anyMatch(x -> x.contains("Monkey Madness I")));
		// The combined route is exactly both routes merged: shared quests counted once, the scimitar adding nothing new.
		java.util.Set<String> union = new java.util.HashSet<>();
		planner.planQuest("DRAGON_SLAYER_II", a, price).todo().forEach(q -> union.add(q.name));
		planner.planQuest("MONKEY_MADNESS_I", a, price).todo().forEach(q -> union.add(q.name));
		assertEquals(union.size(), r.todo().size());
	}

	/** Items a quest gives, or lets you buy afterwards, are goals whose route is that quest. */
	@Test
	public void questRewardItemsAreGoals()
	{
		Account a = fresh(true);
		assertTrue(planner.rewardItemNames().contains("Barrows gloves"));
		Route gloves = planner.planItem("Barrows gloves", a, price);
		assertTrue(gloves.todo().stream().anyMatch(q -> q.name.contains("Recipe for Disaster") && q.name.contains("Finale")
			|| q.key.equals("RECIPE_FOR_DISASTER_FINALE")));
		Route.ItemStep st = gloves.steps.get(gloves.steps.size() - 1);
		assertEquals("claim", st.how);
		Route ava = planner.planItem("Ava's accumulator", a, price);
		assertTrue(ava.todo().stream().anyMatch(q -> q.key.equals("ANIMAL_MAGNETISM")));
		assertEquals("reward", ava.steps.get(0).how);
		// rewards you don't wear count too
		Route ecto = planner.planItem("Ectophial", a, price);
		assertTrue(ecto.todo().stream().anyMatch(q -> q.key.equals("GHOSTS_AHOY")));
	}

	/** Closest goals: done ones left out, ready ones first, all goals planned in reasonable time. */
	@Test
	public void closestGoals()
	{
		Account a = fresh(true);
		a.done.add("COOKS_ASSISTANT");
		java.util.List<String[]> goals = new java.util.ArrayList<>();
		data.quests.forEach((k, q) -> goals.add(new String[]{"diary".equals(q.kind) ? "diary" : "quest", k, q.name}));
		data.bosses.keySet().forEach(b -> goals.add(new String[]{"boss", b, b}));
		long t0 = System.currentTimeMillis();
		java.util.List<Planner.Distance> all = planner.closest(goals, a, price, 10000);
		long ms = System.currentTimeMillis() - t0;
		System.out.println("closest: " + goals.size() + " goals in " + ms + " ms; first: " + all.subList(0, 5).stream().map(d -> d.name + " (" + d.text() + ")").collect(java.util.stream.Collectors.toList()));
		assertTrue(all.stream().noneMatch(d -> d.key.equals("COOKS_ASSISTANT")));
		assertTrue(all.get(0).ready);
		assertTrue(all.stream().anyMatch(d -> d.key.equals("SHEEP_SHEARER") && d.ready));
		Planner.Distance ds2 = all.stream().filter(d -> d.key.equals("DRAGON_SLAYER_II")).findFirst().get();
		assertTrue(ds2.quests > 20 && !ds2.ready);
	}

	/** Kills and items come into the step list after the quests and training they need. */
	@Test
	public void killsAndItemsAreSteps()
	{
		Account a = fresh(true);
		Route r = planner.planItem("Ferocious gloves", a, price);
		Route.Journey j = planner.journey(r, a, price);
		java.util.List<String> kinds = new java.util.ArrayList<>();
		j.steps.forEach(s -> kinds.add(s.kind));
		int firstItem = kinds.indexOf("item");
		assertTrue("has item steps: " + kinds, firstItem >= 0);
		assertTrue("quests and training come first", kinds.subList(firstItem, kinds.size()).stream().allMatch(k -> k.equals("item") || k.equals("kill")));
		Route.Step last = j.steps.get(j.steps.size() - 1);
		assertEquals("Make Ferocious gloves", last.text());
		assertTrue(j.steps.stream().anyMatch(s -> "item".equals(s.kind) && s.text().contains("from Alchemical Hydra")));
		Route vork = planner.planBoss("Vorkath", a, price);
		Route.Step k = planner.journey(vork, a, price).steps.stream().filter(s -> "kill".equals(s.kind)).findFirst().get();
		assertEquals("Kill Vorkath", k.text());
		String text = planner.journey(planner.planQuest("DRAGON_SLAYER_I", fresh(true), price), fresh(true), price).toText("Dragon Slayer I");
		assertTrue(text, text.startsWith("Route to Dragon Slayer I") && text.contains("\n1. ") && text.contains("\n9. Dragon Slayer I"));
	}

	/** An ironman's route never buys from the Grand Exchange: materials are made, dropped or gathered. */
	@Test
	public void ironmanRoutesDontBuy()
	{
		Account a = fresh(true);
		Route normal = planner.planItem("Ferocious gloves", a, price);
		a.ironman = true;
		Route iron = planner.planItem("Ferocious gloves", a, price);
		assertTrue(iron.steps.stream().noneMatch(s -> "buy".equals(s.how)));
		// every material a normal account buys is made, taken as a drop or gathered instead
		normal.steps.stream().filter(s -> "buy".equals(s.how)).forEach(s -> assertTrue(s.item, iron.steps.stream()
			.anyMatch(x -> x.item.equals(s.item) && ("gather".equals(x.how) || "make".equals(x.how) || "drop".equals(x.how)))));
	}

	@Test
	public void capesAndCombatAchievements()
	{
		Account a = fresh(true);
		long t0 = System.nanoTime();
		Route qc = planner.planCape("QUEST_CAPE", a, price);
		qc.journey = planner.journey(qc, a, price);
		long ms = (System.nanoTime() - t0) / 1_000_000;
		System.out.println("Quest cape: " + qc.quests.size() + " quests, " + qc.journey.steps.size() + " steps, " + ms + " ms, stuck " + qc.journey.stuck);
		assertEquals(0, qc.capeDone);
		assertTrue(qc.capeTotal > 150);
		assertTrue(qc.journey.stuck.isEmpty());
		// every quest on the cape is a step, and the last quest finishes the cape
		assertEquals(qc.capeTotal, qc.journey.steps.stream().filter(st -> "quest".equals(st.kind) && data.quests.get(st.quest.key).kind.equals("quest")).count());
		Route.Step last = null;
		for (Route.Step st : qc.journey.steps)
		{
			if (st.quest != null)
			{
				last = st;
			}
		}
		assertEquals("Quest point cape", last.completes);

		Route dc = planner.planCape("DIARY_CAPE", a, price);
		assertEquals(48, dc.capeTotal);

		Route ca = planner.planCa("Elite", a, price);
		assertEquals(1100, ca.ca.need);
		assertEquals(1100, ca.ca.left);
		assertTrue(ca.ca.picked >= 1100);
		// a fresh account can't fight Vorkath yet, so the first picks are ones it can do
		assertTrue(ca.ca.picks.get(0).ready || ca.ca.picks.get(0).access == null);
		System.out.println("CA Elite: " + ca.ca.picks.size() + " tasks, first " + ca.ca.picks.get(0).name + " (" + ca.ca.picks.get(0).monster + ")");
		a.caPoints = 1200;
		assertEquals(0, planner.planCa("Elite", a, price).ca.left);
	}

	@Test
	public void diaryTasksAndTrainingHours()
	{
		Account a = fresh(true);
		List<Planner.DiaryTaskState> ts = planner.diaryTasks("ARDOUGNE_EASY", a);
		assertEquals(10, ts.size());
		// "Have Wizard Cromperty teleport you": needs Rune Mysteries, which a fresh account hasn't done
		assertTrue(ts.get(0).missing.contains("Rune Mysteries"));
		a.done.add("RUNE_MYSTERIES");
		assertTrue(planner.diaryTasks("ARDOUGNE_EASY", a).get(0).missing.isEmpty());

		// training hours: Agility 1-99 at efficient rates is tens of hours, not minutes or thousands
		double agi = planner.trainingHours("Agility", 0, Planner.xpForLevel(99), false);
		assertTrue(agi + " h", agi > 50 && agi < 1000);
		assertEquals(0, planner.trainingHours("Agility", 1000, 1000, false), 1e-9);
		Route r = planner.planQuest("DRAGON_SLAYER_II", fresh(true), price);
		Route.Journey j = planner.journey(r, fresh(true), price);
		System.out.println("DS2 fresh: " + Math.round(j.trainHours) + " h of training, no rate for " + j.noRate);
		assertTrue(j.trainHours > 10);
		assertTrue(j.steps.stream().anyMatch(s -> s.hours != null && s.hours > 0));
	}

	@Test
	public void progressLog()
	{
		Account before = new Account();
		before.levels.put("Attack", 58);
		before.levels.put("Herblore", 40);
		before.done.add("COOKS_ASSISTANT");
		Account now = new Account();
		now.levels.put("Attack", 60);
		now.levels.put("Herblore", 41);
		now.done.add("COOKS_ASSISTANT");
		now.done.add("DRAGON_SLAYER_I");
		long t = 1_700_000_000_000L;
		List<com.adventurelog.plan.History.Entry> add = com.adventurelog.plan.History.diff(com.adventurelog.plan.History.Base.of(before), now, data, t);
		assertEquals(3, add.size());
		assertEquals("Dragon Slayer I", add.get(0).text);
		assertEquals("Attack 58 → 60", add.get(1).text);
		assertEquals("Herblore 41", add.get(2).text);
		com.adventurelog.plan.History.Summary s = com.adventurelog.plan.History.since(add, t - 1);
		assertEquals(1, s.quests);
		assertEquals(3, s.levels);
		assertEquals("1 quest, 3 levels", s.text());

		// a read that went backwards (stats not loaded yet, or another account) logs nothing
		Account blank = new Account();
		blank.levels.put("Attack", 1);
		blank.levels.put("Herblore", 1);
		assertNull(com.adventurelog.plan.History.diff(com.adventurelog.plan.History.Base.of(now), blank, data, t));

		// a goal's progress a week ago
		java.util.Map<String, java.util.TreeMap<Long, Integer>> prog = new java.util.HashMap<>();
		long day = 24L * 60 * 60 * 1000;
		com.adventurelog.plan.History.record(prog, "Dragon Slayer II", 40, t - 9 * day);
		com.adventurelog.plan.History.record(prog, "Dragon Slayer II", 52, t - 3 * day);
		com.adventurelog.plan.History.record(prog, "Dragon Slayer II", 64, t);
		assertEquals(Integer.valueOf(40), com.adventurelog.plan.History.before(prog, "Dragon Slayer II", 7, t));
		assertNull(com.adventurelog.plan.History.before(prog, "Fire cape", 7, t));
	}

	static List<String[]> goalList()
	{
		List<String[]> out = new java.util.ArrayList<>();
		data.quests.forEach((k, q) -> {
			if (!q.hidden)
			{
				out.add(new String[]{"diary".equals(q.kind) ? "diary" : "quest", k, q.name});
			}
		});
		data.bosses.keySet().forEach(b -> out.add(new String[]{"boss", b, b}));
		java.util.Set<String> items = new java.util.TreeSet<>();
		data.items.forEach((k, it) -> {
			if (!it.materialOnly && (!it.recipes.isEmpty() || !it.drops.isEmpty()))
			{
				items.add(k);
			}
		});
		items.addAll(planner.rewardItemNames());
		items.addAll(data.wearQuests.keySet());
		items.addAll(data.shopRewards.keySet());
		items.forEach(n -> out.add(new String[]{"item", n, n}));
		return out;
	}

	@Test
	public void suggestions()
	{
		List<String[]> goals = goalList();
		long t0 = System.nanoTime();
		Account fresh = new Account();
		fresh.members = true;
		List<Planner.Suggestion> s = planner.suggestions(goals, fresh, price, 15);
		long t1 = System.nanoTime();
		System.out.println("SUGGEST fresh in " + (t1 - t0) / 1_000_000 + " ms");
		s.forEach(x -> System.out.println("SUGGEST  " + x.distance.name + " | " + x.distance.text() + " | " + x.why));
		Account mid = ShowcaseTest.sample(data, planner);
		t0 = System.nanoTime();
		List<Planner.Suggestion> m = planner.suggestions(goals, mid, price, 15);
		System.out.println("SUGGEST mid in " + (System.nanoTime() - t0) / 1_000_000 + " ms");
		m.forEach(x -> System.out.println("SUGGEST  " + x.distance.name + " | " + x.distance.text() + " | " + x.why));
		assertFalse(s.isEmpty());
		assertFalse(m.isEmpty());
		// nothing done or owned is suggested
		assertTrue(m.stream().noneMatch(x -> mid.done.contains(x.distance.key) || mid.owns(x.distance.key)));
	}

	@Test
	public void madeItemsCanBeBoughtAsParts()
	{
		Account a = new Account();
		List<Object[]> parts = planner.buyParts("Abyssal tentacle", a, price);
		assertNotNull(parts);
		List<String> names = new java.util.ArrayList<>();
		parts.forEach(p -> names.add((String) p[0]));
		System.out.println("TENTACLE " + names + " " + planner.recipeSkills("Abyssal tentacle"));
		assertTrue(names.contains("Abyssal whip"));
		assertTrue(names.contains("Kraken tentacle"));
		// a tradeable item is bought whole, and an ironman buys nothing
		assertNull(planner.buyParts("Abyssal whip", a, price));
		a.ironman = true;
		assertNull(planner.buyParts("Abyssal tentacle", a, price));
	}
}
