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
}
