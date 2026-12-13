package com.adventurelog;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Units;
import net.runelite.api.Skill;
import net.runelite.client.config.Notification;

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

	enum LampUse
	{
		AUTO("Where it saves the most training"),
		SKILL("The skill below"),
		NONE("Don't count it");

		private final String label;

		LampUse(String label)
		{
			this.label = label;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	@ConfigItem(
		keyName = "lampUse",
		name = "Lamp XP",
		description = "Where the route planner puts XP from lamps, tomes and rewards where you pick the skill"
			+ " (Legends' Quest, Dragon Slayer II, ...). If a lamp can't go into the skill below, it goes where it saves"
			+ " the most training.",
		position = 5
	)
	default LampUse lampUse()
	{
		return LampUse.AUTO;
	}

	@ConfigItem(
		keyName = "lampSkill",
		name = "Lamp skill",
		description = "The skill for lamp XP when \"Lamp XP\" is set to the skill below.",
		position = 6
	)
	default Skill lampSkill()
	{
		return Skill.AGILITY;
	}

	@ConfigItem(
		keyName = "showNextStep",
		name = "Show next step on screen",
		description = "A small box on the game screen with the next step towards the goal you last picked."
			+ " Move it with Alt + drag.",
		position = 7
	)
	default boolean showNextStep()
	{
		return true;
	}

	@ConfigItem(
		keyName = "notifyNextStep",
		name = "Notify when a step is done",
		description = "A notification when you finish a quest on your route or reach the levels a training step asks"
			+ " for, saying what's next.",
		position = 8
	)
	default Notification notifyNextStep()
	{
		return Notification.ON;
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

	@ConfigItem(
		keyName = "notifyGoalReady",
		name = "Notify when a goal is ready",
		description = "A notification when one of your goals (My goals, or the goal you picked last) becomes something you can do now.",
		position = 11
	)
	default Notification notifyGoalReady()
	{
		return Notification.ON;
	}

	@ConfigItem(
		keyName = "dpsPrayers",
		name = "DPS: use prayers",
		description = "Count the best offensive prayer you have (by level, King's Ransom for Piety, and Rigour or Augury once unlocked).",
		position = 9
	)
	default boolean dpsPrayers()
	{
		return true;
	}

	@ConfigItem(
		keyName = "dpsPotions",
		name = "DPS: use potions",
		description = "Count a super combat, ranging or magic potion's boost.",
		position = 10
	)
	default boolean dpsPotions()
	{
		return true;
	}
}
