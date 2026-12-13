package com.adventurelog.plan;

import com.adventurelog.data.GameData;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The player's progress log: quests, diaries and levels finished, found by comparing the account
 * between reads. Kept in the player's RuneLite settings; nothing leaves the client.
 */
public class History
{
	/** The most entries kept; older ones are dropped. */
	public static final int MAX = 400;
	/** How long a goal's daily progress is kept, in days. */
	public static final int KEEP_DAYS = 120;

	public static class Entry
	{
		public long t;
		/** quest, miniquest, diary or level */
		public String kind;
		/** The quest key or skill name. */
		public String key;
		/** What's shown: "Dragon Slayer I", "Attack 60". */
		public String text;
		/** For levels: the level reached. */
		public int level;

		public Entry()
		{
		}

		public Entry(long t, String kind, String key, String text, int level)
		{
			this.t = t;
			this.kind = kind;
			this.key = key;
			this.text = text;
			this.level = level;
		}
	}

	/** What the log compares against: the account's levels and finished quests at the last read. */
	public static class Base
	{
		public Map<String, Integer> levels = new HashMap<>();
		public Set<String> done = new HashSet<>();

		public static Base of(Account a)
		{
			Base b = new Base();
			b.levels.putAll(a.levels);
			b.done.addAll(a.done);
			return b;
		}
	}

	/**
	 * What changed from base to now. Returns null when the two reads don't look like the same account
	 * moving forward (a level went down or finished quests went missing, as when the client hasn't
	 * loaded the stats yet, or another account logged in): the caller then starts again from now.
	 */
	public static List<Entry> diff(Base before, Account now, GameData data, long t)
	{
		if (before == null || before.levels.isEmpty() || now.levels.isEmpty())
		{
			return null;
		}
		for (Map.Entry<String, Integer> e : before.levels.entrySet())
		{
			Integer l = now.levels.get(e.getKey());
			if (l == null || l < e.getValue())
			{
				return null;
			}
		}
		if (!now.done.containsAll(before.done))
		{
			return null;
		}
		List<Entry> out = new ArrayList<>();
		for (String k : now.done)
		{
			if (before.done.contains(k))
			{
				continue;
			}
			GameData.Quest q = data.quests.get(k);
			if (q != null)
			{
				out.add(new Entry(t, q.kind == null ? "quest" : q.kind, k, q.name, 0));
			}
		}
		out.sort((a, b) -> a.text.compareTo(b.text));
		new TreeMap<>(now.levels).forEach((skill, l) -> {
			int was = before.levels.getOrDefault(skill, l);
			if (l > was)
			{
				// one entry per skill per read: "Attack 58 → 60" when several levels came at once
				out.add(new Entry(t, "level", skill, skill + " " + (l - was > 1 ? was + " → " + l : String.valueOf(l)), l));
			}
		});
		return out;
	}

	/** Add new entries to the log, newest last, keeping at most MAX. */
	public static List<Entry> append(List<Entry> log, List<Entry> add)
	{
		List<Entry> out = new ArrayList<>(log == null ? List.of() : log);
		out.addAll(add);
		return out.size() > MAX ? new ArrayList<>(out.subList(out.size() - MAX, out.size())) : out;
	}

	/** Counts for a stretch of time. */
	public static class Summary
	{
		public int quests;
		public int diaries;
		public int levels;

		public boolean isEmpty()
		{
			return quests + diaries + levels == 0;
		}

		public String text()
		{
			List<String> p = new ArrayList<>();
			if (quests > 0)
			{
				p.add(quests + (quests == 1 ? " quest" : " quests"));
			}
			if (diaries > 0)
			{
				p.add(diaries + (diaries == 1 ? " diary" : " diaries"));
			}
			if (levels > 0)
			{
				p.add(levels + (levels == 1 ? " level" : " levels"));
			}
			return p.isEmpty() ? "nothing yet" : String.join(", ", p);
		}
	}

	/** What the log holds since a time. Levels count every level gained, not entries. */
	public static Summary since(List<Entry> log, long from)
	{
		Summary s = new Summary();
		Map<String, Integer> last = new HashMap<>();
		for (Entry e : log)
		{
			if (e.t < from)
			{
				if ("level".equals(e.kind))
				{
					last.put(e.key, e.level);
				}
				continue;
			}
			if ("level".equals(e.kind))
			{
				int was = last.containsKey(e.key) ? last.get(e.key) : levelBefore(e);
				s.levels += Math.max(1, e.level - was);
				last.put(e.key, e.level);
			}
			else if ("diary".equals(e.kind))
			{
				s.diaries++;
			}
			else
			{
				s.quests++;
			}
		}
		return s;
	}

	/** The level before an entry, from its text ("Attack 58 → 60"), else one less. */
	private static int levelBefore(Entry e)
	{
		int i = e.text.indexOf(" → ");
		if (i > 0)
		{
			try
			{
				return Integer.parseInt(e.text.substring(e.text.lastIndexOf(' ', i - 1) + 1, i));
			}
			catch (NumberFormatException ex)
			{
				// fall through
			}
		}
		return e.level - 1;
	}

	public static long epochDay(long t)
	{
		return Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay();
	}

	public static LocalDate date(long t)
	{
		return LocalDate.ofEpochDay(epochDay(t));
	}

	/**
	 * Record a goal's progress for today in a {goal: {epochDay: percent}} map, dropping days older
	 * than KEEP_DAYS. Returns true if anything changed.
	 */
	public static boolean record(Map<String, TreeMap<Long, Integer>> progress, String goal, int pct, long t)
	{
		long day = epochDay(t);
		TreeMap<Long, Integer> days = progress.computeIfAbsent(goal, k -> new TreeMap<>());
		Integer was = days.put(day, pct);
		days.headMap(day - KEEP_DAYS).clear();
		return was == null || was != pct;
	}

	/** A goal's progress on the last recorded day at least `days` ago, else its earliest, or null if none before today. */
	public static Integer before(Map<String, TreeMap<Long, Integer>> progress, String goal, int days, long t)
	{
		TreeMap<Long, Integer> d = progress.get(goal);
		if (d == null)
		{
			return null;
		}
		long today = epochDay(t);
		Map.Entry<Long, Integer> e = d.floorEntry(today - days);
		if (e == null)
		{
			e = d.firstEntry();
		}
		return e == null || e.getKey() >= today ? null : e.getValue();
	}
}
