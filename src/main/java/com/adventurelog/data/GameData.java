package com.adventurelog.data;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Everything in data/*.json that the plugin uses, as Gson reads it. */
public class GameData
{
	public Map<String, Quest> quests = Collections.emptyMap();
	public Map<String, Boss> bosses = Collections.emptyMap();
	public Map<String, Item> items = Collections.emptyMap();
	public Map<String, SlayerTask> tasks = Collections.emptyMap();
	/** Each Slayer master's task weights: master -> task -> weight (and the unlock it needs, if any). */
	public Map<String, Map<String, TaskWeight>> weights = Collections.emptyMap();

	public static class TaskWeight
	{
		public int weight;
		/** The Slayer reward unlock the task needs ("Watch the birdie"), or null. */
		public String unlock;
	}
	/** Tradeable items by name: the id (for live prices) and the generator's snapshot price. */
	public Map<String, Price> prices = Collections.emptyMap();
	/** Combat bonuses of recommended gear, by item name. */
	public Map<String, Bonuses> gear = Collections.emptyMap();
	/** Quests that must be done to wear an item, from the quests' rewards and the items' Wiki pages. */
	public Map<String, List<String>> wearQuests = Collections.emptyMap();

	/** Each achievement diary's tasks and what each needs (skills, quests, combat), by diary key. */
	public Map<String, List<DiaryTask>> diaryTasks = Collections.emptyMap();

	public static class DiaryTask
	{
		public String task;
		public List<Req> requires = Collections.emptyList();
	}

	/** XP an hour by skill and XP bracket ("main" and "ironman"), from Wise Old Man's efficient rates. */
	public Map<String, Map<String, List<Rate>>> trainingRates = Collections.emptyMap();

	/** Visible skill boosts you can buy, by skill, strongest first (Wiki "Temporary skill boost"). */
	public Map<String, List<Boost>> boosts = Collections.emptyMap();

	/** Slayer reward shop unlocks and extensions, with their point costs (Wiki "Slayer Rewards"). */
	public List<SlayerReward> slayerRewards = Collections.emptyList();
	/** Points by master: per task, then the 10th, 50th, 100th, 250th and 1,000th task in a row. */
	public Map<String, int[]> pointsPerTask = Collections.emptyMap();

	public static class SlayerReward
	{
		public String name;
		/** "unlock", "extend" or "buy". */
		public String kind;
		public int cost;
		public String notes;
		/** The game variable that is set once you have it, when known. */
		public Integer varbit;
	}

	/** Untradeable gear bought with a minigame's or activity's points (Void, Graceful, ...), by item. */
	public Map<String, ShopReward> shopRewards = Collections.emptyMap();

	public static class ShopReward
	{
		public int cost;
		public String currency;
		public String shop;

		/** "250 Void Knight commendation points", "35 Marks of grace". */
		public String costText()
		{
			String c = currency;
			if (cost != 1 && c.startsWith("Mark of "))
			{
				c = "Marks of " + c.substring(8);
			}
			return java.text.NumberFormat.getIntegerInstance(java.util.Locale.ENGLISH).format(cost) + " " + c;
		}
	}

	public static class Boost
	{
		public String item;
		public int min;
		public int max;
		/** Exact formula when the Wiki gives one: base + floor(level * pct). */
		public Integer base;
		public Double pct;

		/** Levels this boost adds at a base level. A range without a formula is scaled from level 1 to 99. */
		public int at(int level)
		{
			if (base != null && pct != null)
			{
				return base + (int) Math.floor(level * pct);
			}
			if (max == min)
			{
				return min;
			}
			return min + (int) Math.floor((max - min) * (Math.max(1, Math.min(99, level)) - 1) / 98.0);
		}
	}

	public static class Rate
	{
		public int startExp;
		public int rate;
		public String method;
	}

	/** Combat Achievement tiers (points each task is worth, points to reach it), lowest first. */
	public Map<String, CaTier> caTiers = Collections.emptyMap();
	public List<CaTask> caTasks = Collections.emptyList();

	public static class CaTier
	{
		public int points;
		public int required;
	}

	public static class CaTask
	{
		public int id;
		public String name;
		public String tier;
		public String monster;
		public String type;
		public String task;
	}

	/** Elemental combat spells of the standard spellbook, lowest level first. */
	public List<Spell> spells = Collections.emptyList();

	public static class Spell
	{
		public String name;
		public String element;
		public int level;
		public Integer damage;
	}

	/**
	 * Wear requirements of recommended gear (item name -> skill -> level), read at run time from the
	 * game's own item data by the plugin. Empty until then, and in tests unless a test fills it.
	 */
	public final Map<String, Map<String, Integer>> wearReqs = new java.util.concurrent.ConcurrentHashMap<>();

	public static class Bonuses
	{
		public Integer id;
		public String slot;
		/** Quests needed to get or wield it, as the item's Wiki page states them. */
		public List<String> quests = Collections.emptyList();
		public int stab;
		public int slash;
		public int crush;
		public int ranged;
		public int magic;
		public int str;
		public int rstr;
		public double mdmg;
		public int prayer;
		public int speed;
		/** A weapon's type on the Wiki: "Bow", "Crossbow", "Thrown", "Whip", ... */
		public String type;
	}

	public static class Price
	{
		public int id;
		public long price;
	}

	public static class Quest
	{
		public String name;
		public String kind; // quest, miniquest, diary
		public boolean members;
		public String difficulty;
		public Integer gameId;
		/** For entries not in RuneLite's Quest enum (diaries, some miniquests): the variable that marks them done. */
		public DoneVar doneVar;
		public int qpReward;
		/** The Wiki's length: "Very Short", "Short", "Medium", "Long", "Very Long" (null when not given). */
		public String length;
		/** Fixed experience the quest gives on completion, by skill. */
		public Map<String, Double> xpReward = Collections.emptyMap();
		/** Rewards the planner can't spend (Monkey Madness I's packages and the like), as the Wiki words them. */
		public List<String> xpChoices = Collections.emptyList();
		/** Lamps, tomes and rewards where you pick the skill. */
		public List<Lamp> lamps = Collections.emptyList();
		/** Items the quest gives (how "reward") or lets you buy afterwards (how "buy"), as the Wiki's rewards box words them. */
		public List<RewardItem> rewardItems = Collections.emptyList();
		public boolean hidden;
		public List<String> variants;
		public List<Req> requires = Collections.emptyList();
	}

	public static class RewardItem
	{
		public String name;
		public String how;
		public String text;
	}

	/** count x xp, each in one of skills ("any" for any skill) at minLevel or above. */
	public static class Lamp
	{
		public int count;
		public double xp;
		public List<String> skills = Collections.emptyList();
		public int minLevel;
		public String text;

		public boolean allows(String skill)
		{
			return skills.contains("any") || skills.contains(skill);
		}
	}

	public static class DoneVar
	{
		public String kind; // varbit or varp
		public int id;
		public int value;
	}

	public static class Boss
	{
		public String name;
		public String wiki;
		public List<Req> requires = Collections.emptyList();
		public List<String> drops = Collections.emptyList();
		/** The boss's own stats (one per form), and the gear its Wiki strategy page recommends. */
		public List<Monster> monsters = Collections.emptyList();
		public List<GearStyle> styles = Collections.emptyList();
		/** Where the strategy is, when it's not "Boss/Strategies" (e.g. Barrows/Strategies). */
		public String strategyPage;
	}

	public static class Item
	{
		public String name;
		public boolean materialOnly;
		public List<String> drops = Collections.emptyList();
		public List<Recipe> recipes = Collections.emptyList();
	}

	public static class Recipe
	{
		public List<Material> materials = Collections.emptyList();
		public List<Req> skills = Collections.emptyList();
		public String tools;
		public String facility;
	}

	public static class Material
	{
		public String item;
		public int qty;
	}

	public static class SlayerTask
	{
		public String name;
		public String page;
		public List<Req> requires = Collections.emptyList();
		public List<Monster> monsters = Collections.emptyList();
		public List<Location> locations = Collections.emptyList();
		public List<GearStyle> styles = Collections.emptyList();
	}

	public static class Monster
	{
		/** Not from the data: set for a boss fought off task, so the Slayer helmet doesn't count. */
		public transient boolean offTask;
		public String name;
		public String page;
		public String version;
		public Integer npcId;
		public Integer combat;
		public Integer hp;
		public Map<String, Integer> defence = Collections.emptyMap();
		public Integer defenceLevel;
		public Integer magicLevel;
		public List<String> attributes = Collections.emptyList();
		public List<String> attackStyle = Collections.emptyList();
		public String weakness;
		public Integer weaknessPct;
		public String cannonImmune;
		public String aggressive;
	}

	public static class Location
	{
		public String name;
		public List<int[]> pins = Collections.emptyList();
		public int plane;
		public Integer amount;
		public boolean multi;
		public boolean cannon;
		public boolean safespot;
		/** true, or the lowest Wilderness level of the spot; absent outside the Wilderness. */
		public com.google.gson.JsonPrimitive wilderness;
		public boolean taskOnly;
		public String notes;
		/** Alternative requirement sets; any one opens a route. Null when no route was found. */
		public List<List<Req>> access;
		/** The pin itself is not on the route data's map: access was judged from the nearest place it reaches. */
		public boolean accessApprox;

		public boolean inWilderness()
		{
			return wilderness != null && (wilderness.isNumber() || wilderness.getAsBoolean());
		}
	}

	public static class GearStyle
	{
		public String style;
		public Map<String, List<GearPick>> slots = Collections.emptyMap();
	}

	public static class GearPick
	{
		public String item;
		public List<String> or = Collections.emptyList();
		public String note;
	}
}
