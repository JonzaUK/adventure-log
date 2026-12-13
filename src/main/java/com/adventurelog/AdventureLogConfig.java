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
}
