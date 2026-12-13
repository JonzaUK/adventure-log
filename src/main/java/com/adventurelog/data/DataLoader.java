package com.adventurelog.data;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import com.google.gson.reflect.TypeToken;

/** Reads the bundled data files (built by tools/regenerate.sh). */
public final class DataLoader
{
	private DataLoader()
	{
	}

	public static GameData load(Gson gson) throws IOException
	{
		GameData d = new GameData();
		d.quests = read(gson, "quests.json", "quests", new TypeToken<Map<String, GameData.Quest>>(){}.getType());
		d.bosses = read(gson, "bosses.json", "bosses", new TypeToken<Map<String, GameData.Boss>>(){}.getType());
		d.items = read(gson, "items.json", "items", new TypeToken<Map<String, GameData.Item>>(){}.getType());
		d.tasks = read(gson, "slayer.json", "tasks", new TypeToken<Map<String, GameData.SlayerTask>>(){}.getType());
		d.weights = read(gson, "slayer.json", "weights", new TypeToken<java.util.LinkedHashMap<String, java.util.LinkedHashMap<String, GameData.TaskWeight>>>(){}.getType());
		d.prices = read(gson, "prices.json", "prices", new TypeToken<Map<String, GameData.Price>>(){}.getType());
		d.gear = read(gson, "gear.json", "items", new TypeToken<Map<String, GameData.Bonuses>>(){}.getType());
		d.wearQuests = read(gson, "gear.json", "wearQuests", new TypeToken<Map<String, java.util.List<String>>>(){}.getType());
		d.spells = read(gson, "gear.json", "spells", new TypeToken<java.util.List<GameData.Spell>>(){}.getType());
		d.diaryTasks = read(gson, "diary_tasks.json", "diaries", new TypeToken<Map<String, java.util.List<GameData.DiaryTask>>>(){}.getType());
		d.slayerRewards = read(gson, "slayer_rewards.json", "rewards", new TypeToken<java.util.List<GameData.SlayerReward>>(){}.getType());
		d.pointsPerTask = read(gson, "slayer_rewards.json", "pointsPerTask", new TypeToken<Map<String, int[]>>(){}.getType());
		d.shopRewards = read(gson, "shop_rewards.json", "items", new TypeToken<Map<String, GameData.ShopReward>>(){}.getType());
		d.boosts = read(gson, "boosts.json", "boosts", new TypeToken<Map<String, java.util.List<GameData.Boost>>>(){}.getType());
		d.trainingRates = read(gson, "training_rates.json", "rates", new TypeToken<Map<String, Map<String, java.util.List<GameData.Rate>>>>(){}.getType());
		d.caTiers = read(gson, "combat_achievements.json", "tiers", new TypeToken<java.util.LinkedHashMap<String, GameData.CaTier>>(){}.getType());
		d.caTasks = read(gson, "combat_achievements.json", "tasks", new TypeToken<java.util.List<GameData.CaTask>>(){}.getType());
		return d;
	}

	private static <T> T read(Gson gson, String file, String key, Type type) throws IOException
	{
		try (InputStream in = DataLoader.class.getResourceAsStream("/com/adventurelog/data/" + file))
		{
			if (in == null)
			{
				throw new IOException("missing bundled data file " + file);
			}
			try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8))
			{
				JsonObject root = gson.fromJson(r, JsonObject.class);
				return gson.fromJson(root.get(key), type);
			}
		}
	}
}
