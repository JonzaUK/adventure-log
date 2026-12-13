package com.adventurelog.data;

import java.util.List;

/**
 * One requirement edge from the generated data files. Which fields are set depends on {@link #type}:
 * quest (quest, state), skill (skill, level, boostable), skillsum (skills, level), qp / kudos (amount),
 * combat (level, soft), any / all (of, text), ironman (is), boss (boss), obtain (item, qty),
 * task / other / item (text, blocking, firstTimeOnly).
 */
public class Req
{
	public String type;
	public String quest;
	public String state;
	public String skill;
	public int level;
	public boolean boostable;
	public List<String> skills;
	public int amount;
	public boolean soft;
	public boolean is;
	public List<Req> of;
	public String text;
	public Boolean blocking;
	public boolean firstTimeOnly;
	public String boss;
	public String item;
	public int qty;
	public String from;

	public boolean startedIsEnough()
	{
		return state != null && !"finished".equals(state);
	}
}
