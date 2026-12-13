package com.adventurelog;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Units;

@ConfigGroup(AdventureLogConfig.GROUP)
public interface AdventureLogConfig extends Config
{
	String GROUP = "adventurelog";

	@ConfigItem(
		keyName = "gearBudget",
		name = "Gear budget",
		description = "How much you are willing to spend on Slayer gear upgrades, in thousands of coins (1000 = 1M)",
		position = 1
	)
	@Units("k")
	default int gearBudget()
	{
		return 10_000;
	}

	@ConfigItem(
		keyName = "followTask",
		name = "Follow Slayer task",
		description = "Switch the Slayer tab to your current task when you get a new one",
		position = 2
	)
	default boolean followTask()
	{
		return true;
	}

	@ConfigItem(
		keyName = "showOnWorldMap",
		name = "Mark Slayer spots on map",
		description = "Mark the locations of the task shown in the Slayer tab on the world map",
		position = 3
	)
	default boolean showOnWorldMap()
	{
		return true;
	}

	@ConfigItem(
		keyName = "sendToDpsCalculator",
		name = "Send gear to DPS calculator",
		description = "Adds a link that sends your three suggested gear sets, your combat levels and the task's monster to the"
			+ " OSRS Wiki DPS calculator's server (tools.runescape.wiki), which makes a share link and opens it."
			+ " Nothing is sent unless you click that link.",
		warning = "This sends your gear sets and combat levels to the OSRS Wiki DPS calculator's server, a third party"
			+ " not controlled by RuneLite, when you click \"Open in DPS calculator\". Turn it on?",
		position = 4
	)
	default boolean sendToDpsCalculator()
	{
		return false;
	}
}
