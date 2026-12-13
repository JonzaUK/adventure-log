package com.adventurelog.ui;

import com.adventurelog.slayer.SlayerAdvisor;
import java.util.List;

/** What the panel asks the plugin to do in the game client. */
public interface PanelActions
{
	/** Mark these Slayer locations on the world map (an empty list clears the markers). */
	void showOnMap(String task, List<SlayerAdvisor.Place> places);

	/** Ask the Shortest Path plugin, if installed, to show the way to this tile. */
	void pathTo(int x, int y, int plane);


	/**
	 * An item's in-game icon, or null if the item's id is not known. The image may still be loading:
	 * onLoaded runs (on the Swing thread) once it has been drawn.
	 */
	java.awt.image.BufferedImage itemImage(String item, Runnable onLoaded);

	/** A skill's icon, or null. */
	java.awt.image.BufferedImage skillIcon(String skill);

	/** Open the large Adventure Log window. */
	void openWindow();

	/** The player's goal list, {kind, key, name} each, in order. */
	default List<String[]> myGoals()
	{
		return MEMORY;
	}

	/** Save the goal list (the panel and window both change it). */
	default void setMyGoals(List<String[]> goals)
	{
		if (goals != MEMORY)
		{
			MEMORY.clear();
			MEMORY.addAll(goals);
		}
	}

	/** The progress log, oldest first. */
	default List<com.adventurelog.plan.History.Entry> history()
	{
		return HISTORY;
	}

	/** Note a goal's progress for today, to show how far it moved this week. */
	default void recordProgress(String goal, int pct)
	{
		com.adventurelog.plan.History.record(PROGRESS, goal, pct, System.currentTimeMillis());
	}

	/** A goal's progress at least this many days ago (or the earliest noted, if later), or null if none before today. */
	default Integer progressBefore(String goal, int days)
	{
		return com.adventurelog.plan.History.before(PROGRESS, goal, days, System.currentTimeMillis());
	}

	/** Empty the progress log. */
	default void clearHistory()
	{
		HISTORY.clear();
		PROGRESS.clear();
	}

	/** Where the defaults keep the log and progress, for tests and previews. */
	List<com.adventurelog.plan.History.Entry> HISTORY = new java.util.concurrent.CopyOnWriteArrayList<>();
	java.util.Map<String, java.util.TreeMap<Long, Integer>> PROGRESS = new java.util.concurrent.ConcurrentHashMap<>();

	/** Where the defaults keep the list, for tests and previews. */
	List<String[]> MEMORY = new java.util.concurrent.CopyOnWriteArrayList<>();
}
