package com.adventurelog.ui;

import com.adventurelog.plan.Account;
import com.adventurelog.plan.Planner;
import com.adventurelog.plan.Route;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.PanelComponent;
import net.runelite.client.ui.overlay.components.ProgressBarComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;

/**
 * A small box on the game screen with the next step towards the goal you last picked: the quest to do,
 * or what to train with a bar for each skill. Information only: it reads the plan and draws text.
 */
public class NextStepOverlay extends OverlayPanel
{
	/** What the box shows: the plan and the account it was made for. Null hides the box. */
	public static final class State
	{
		public final Route route;
		public final Route.Journey journey;
		public final Account account;

		public State(Route route, Route.Journey journey, Account account)
		{
			this.route = route;
			this.journey = journey;
			this.account = account;
		}
	}

	private static final Color GOLD = new Color(0xFF, 0xB8, 0x3F);
	private static final Color DIM = new Color(0xB0, 0xA8, 0x98);
	private static final Color GREEN = new Color(0x6F, 0xCF, 0x6F);
	private static final NumberFormat NUM = NumberFormat.getIntegerInstance(Locale.ENGLISH);

	private final Supplier<State> state;
	private final Supplier<Boolean> enabled;
	private final java.util.function.ToIntFunction<String> liveXp;

	/** liveXp: the player's XP in a skill right now, so the bars move with every XP drop. */
	public NextStepOverlay(Supplier<State> state, Supplier<Boolean> enabled, java.util.function.ToIntFunction<String> liveXp)
	{
		this.state = state;
		this.enabled = enabled;
		this.liveXp = liveXp;
		setPosition(OverlayPosition.TOP_LEFT);
		panelComponent.setPreferredSize(new Dimension(200, 0));
	}

	@Override
	public Dimension render(Graphics2D g)
	{
		State s = state.get();
		if (!enabled.get() || s == null)
		{
			return null;
		}
		fill(panelComponent, s, liveXp);
		return super.render(g);
	}

	private static String shortXp(double xp)
	{
		return xp >= 1e6 ? String.format(Locale.ENGLISH, "%.2fM", xp / 1e6) : xp >= 1e4 ? String.format(Locale.ENGLISH, "%.1fk", xp / 1e3) : NUM.format(Math.round(xp));
	}

	/** Fill a panel with the next step; separate so it can be drawn outside the game for previews. */
	public static void fill(PanelComponent p, State s, java.util.function.ToIntFunction<String> liveXp)
	{
		p.getChildren().add(TitleComponent.builder().text("Adventure Log").color(GOLD).build());
		p.getChildren().add(LineComponent.builder().left("Goal").right(s.route.goal).rightColor(Color.WHITE).leftColor(DIM).build());
		Route.Step st = s.journey.first();
		if (st == null)
		{
			p.getChildren().add(LineComponent.builder().left("You meet every requirement.").leftColor(GREEN).build());
			return;
		}
		if (st.quest != null)
		{
			p.getChildren().add(LineComponent.builder().left("start".equals(st.kind) ? "Start" : "Next quest").leftColor(DIM)
				.right("qp".equals(st.reason) ? "+" + st.qpGain + " QP" : "xp".equals(st.reason) ? "saves training" : "")
				.rightColor(GOLD).build());
			p.getChildren().add(LineComponent.builder().left(st.quest.name).leftColor(Color.WHITE).build());
			for (Route.Boost b : st.boosts)
			{
				p.getChildren().add(LineComponent.builder().left("Boost " + b.skill + " to " + b.to).right(b.item).leftColor(GOLD).rightColor(Color.WHITE).build());
			}
			if (!st.levels.isEmpty())
			{
				StringBuilder b = new StringBuilder();
				st.levels.forEach((k, v) -> b.append(b.length() > 0 ? ", " : "").append(k).append(" ").append(v[1]));
				p.getChildren().add(LineComponent.builder().left("Takes you to " + b).leftColor(GREEN).build());
			}
		}
		else if ("kill".equals(st.kind) || "item".equals(st.kind))
		{
			p.getChildren().add(LineComponent.builder().left("kill".equals(st.kind) ? "Next kill" : "Next item").leftColor(DIM).build());
			p.getChildren().add(LineComponent.builder().left(st.text()).leftColor(Color.WHITE).build());
		}
		else if (st.levels.isEmpty())
		{
			p.getChildren().add(LineComponent.builder().left("Raise combat level to " + st.need).leftColor(GOLD).build());
		}
		else
		{
			String why = "combat".equals(st.kind) ? "for combat " + st.need : st.forWhat.equals(s.route.goal) ? "" : st.forWhat;
			p.getChildren().add(LineComponent.builder().left("Train").leftColor(GOLD).build());
			if (!why.isEmpty())
			{
				p.getChildren().add(LineComponent.builder().left(why.startsWith("for ") ? why : "for " + why).leftColor(DIM).build());
			}
			for (Map.Entry<String, int[]> e : st.levels.entrySet())
			{
				String skill = e.getKey();
				int from = Planner.xpForLevel(e.getValue()[0]);
				int to = Planner.xpForLevel(e.getValue()[1]);
				Integer xp = s.account.xp.get(skill);
				double now = liveXp != null ? liveXp.applyAsInt(skill) : xp != null ? xp : Planner.xpForLevel(s.account.level(skill));
				ProgressBarComponent bar = new ProgressBarComponent();
				bar.setMinimum(from);
				bar.setMaximum(to);
				bar.setValue(Math.min(now, to));
				bar.setLabelDisplayMode(ProgressBarComponent.LabelDisplayMode.TEXT_ONLY);
				bar.setLeftLabel(skill + " " + e.getValue()[0] + "-" + e.getValue()[1]);
				bar.setRightLabel(now >= to ? "done" : shortXp(to - now) + " xp to go");
				bar.setForegroundColor(new Color(0x2E, 0x8B, 0x2E));
				bar.setBackgroundColor(new Color(0x5A, 0x1A, 0x12));
				p.getChildren().add(bar);
			}
		}
		int left = s.journey.steps.size() - 1;
		if (left > 0)
		{
			Route.Step then = s.journey.steps.get(1);
			p.getChildren().add(LineComponent.builder().left("Then").leftColor(DIM)
				.right(then.quest != null ? then.quest.name : "train").rightColor(DIM).build());
			p.getChildren().add(LineComponent.builder().left(left + " more step" + (left == 1 ? "" : "s")).leftColor(DIM).build());
		}
	}
}
