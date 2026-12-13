package com.adventurelog.slayer;

import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * The import format of the OSRS Wiki DPS calculator (tools.runescape.wiki/osrs-dps, its
 * ImportableData, serialization version 13): one loadout per suggested gear set, the player's
 * levels, on task, against the task's monster. Items and the monster are given by id; the
 * calculator fills in their stats itself.
 */
public final class DpsCalcLink
{
	public static final String API = "https://tools.runescape.wiki/osrs-dps/shortlink";
	public static final String PAGE = "https://tools.runescape.wiki/osrs-dps/?id=";
	private static final String[] CALC_SLOTS = {"head", "cape", "neck", "ammo", "weapon", "body", "shield", "legs", "hands", "feet", "ring"};
	private static final String[][] SKILLS = {{"atk", "Attack"}, {"str", "Strength"}, {"def", "Defence"}, {"hp", "Hitpoints"},
		{"ranged", "Ranged"}, {"magic", "Magic"}, {"prayer", "Prayer"}, {"mining", "Mining"}, {"herblore", "Herblore"}, {"farming", "Farming"}};

	private DpsCalcLink()
	{
	}

	/** Null when the monster has no id or no set has any item with a known id. */
	public static JsonObject payload(SlayerAdvisor.Advice ad, Account a, GameData data)
	{
		if (ad.monster == null || ad.monster.npcId == null || ad.gear == null)
		{
			return null;
		}
		JsonObject skills = new JsonObject();
		for (String[] s : SKILLS)
		{
			skills.addProperty(s[0], a.level(s[1]));
		}
		JsonArray loadouts = new JsonArray();
		String[] names = {"Yours", "Budget", "Best"};
		int withItems = 0;
		for (int tier = 0; tier < 3; tier++)
		{
			JsonObject equipment = new JsonObject();
			int n = 0;
			for (String slot : CALC_SLOTS)
			{
				String item = null;
				for (SlayerAdvisor.Slot s : ad.slots)
				{
					if (s.slot.equals(slot))
					{
						item = tier == 0 ? s.yours : tier == 1 ? s.budget : s.bis;
					}
				}
				Integer id = id(item, data);
				if (id != null)
				{
					JsonObject piece = new JsonObject();
					piece.addProperty("id", id);
					equipment.add(slot, piece);
					n++;
				}
			}
			if (n == 0)
			{
				continue;
			}
			withItems++;
			JsonObject buffs = new JsonObject();
			buffs.addProperty("onSlayerTask", true);
			JsonObject loadout = new JsonObject();
			loadout.addProperty("name", names[tier] + " (" + ad.gear.style + ")");
			loadout.add("skills", skills);
			loadout.add("equipment", equipment);
			loadout.add("buffs", buffs);
			loadouts.add(loadout);
		}
		if (withItems == 0)
		{
			return null;
		}
		JsonObject monster = new JsonObject();
		monster.addProperty("id", ad.monster.npcId);
		if (ad.monster.version != null)
		{
			monster.addProperty("version", ad.monster.version);
		}
		monster.add("inputs", new JsonObject());
		JsonObject out = new JsonObject();
		out.addProperty("serializationVersion", 13);
		out.add("loadouts", loadouts);
		out.add("monster", monster);
		return out;
	}

	private static Integer id(String item, GameData data)
	{
		if (item == null)
		{
			return null;
		}
		GameData.Bonuses g = data.gear.get(item);
		if (g != null && g.id != null)
		{
			return g.id;
		}
		GameData.Price p = data.prices.get(item);
		return p != null ? p.id : null;
	}
}
