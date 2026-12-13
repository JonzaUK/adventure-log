package com.adventurelog;

import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.Planner;
import com.adventurelog.slayer.SlayerAdvisor;
import com.adventurelog.ui.AdventureLogPanel;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.Test;
import static org.junit.Assert.assertTrue;

/** Builds the sidebar off-screen with a sample account and saves pictures of both tabs to build/preview/. */
public class PanelPreviewTest
{
	@Test
	public void rendersBothTabs() throws Exception
	{
		System.setProperty("java.awt.headless", "true");
		PlannerTest.load();
		GameData data = PlannerTest.data;
		Planner planner = new Planner(data);
		AdventureLogConfig config = new AdventureLogConfig()
		{
		};
		Account a = new Account();
		for (String s : Planner.SKILLS)
		{
			a.levels.put(s, 70);
		}
		a.done.add("PRIEST_IN_PERIL");
		a.done.add("DRAGON_SLAYER_I");
		a.owned.put("Abyssal whip", 1);
		a.owned.put("Dragon defender", 1);
		a.owned.put("Barrows gloves", 1);
		a.bankSeen = true;
		File dir = new File("build/preview");
		dir.mkdirs();
		final AdventureLogPanel[] panel = new AdventureLogPanel[1];
		SwingUtilities.invokeAndWait(() -> {
			panel[0] = new AdventureLogPanel(data, planner, new SlayerAdvisor(data, planner), config, PlannerTest.price, new com.adventurelog.ui.PanelActions()
			{
				public void showOnMap(String task, java.util.List<SlayerAdvisor.Place> places)
				{
				}

				public void pathTo(int x, int y, int plane)
				{
				}

				public void openInCalculator(com.google.gson.JsonObject payload)
				{
				}

				public BufferedImage itemImage(String item, Runnable onLoaded)
				{
					return null;
				}

				public BufferedImage skillIcon(String skill)
				{
					return null;
				}

				public void openWindow()
				{
				}
			});
			panel[0].update(a, "Abyssal demons", "Catacombs of Kourend", true);
			find(panel[0], JTextField.class).setText("Dragon Slayer II");
			JList<?> list = find(panel[0], JList.class);
			list.setSelectedIndex(0);
		});
		save(panel[0], new File(dir, "goals.png"));
		SwingUtilities.invokeAndWait(() -> WindowPreviewTest.click(panel[0], "Slayer"));
		save(panel[0], new File(dir, "slayer.png"));
		SwingUtilities.invokeAndWait(() -> {
			// the Slayer tab's whole page, not just what fits in the sidebar
			javax.swing.JEditorPane page = (javax.swing.JEditorPane) WindowPreviewTest.all(panel[0]).stream()
				.filter(c -> c instanceof javax.swing.JEditorPane).skip(1).findFirst().orElseThrow(IllegalStateException::new);
			page.setSize(220, 10);
			page.setSize(220, page.getPreferredSize().height);
			BufferedImage img = new BufferedImage(page.getWidth(), page.getHeight(), BufferedImage.TYPE_INT_RGB);
			page.paint(img.getGraphics());
			try
			{
				ImageIO.write(img, "png", new File(dir, "slayer-full.png"));
			}
			catch (Exception e)
			{
				throw new RuntimeException(e);
			}
		});
		assertTrue(new File(dir, "slayer.png").length() > 0);
	}

	private static void save(Component c, File f) throws Exception
	{
		SwingUtilities.invokeAndWait(() -> {
			c.setSize(242, 900);
			layout(c);
			BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
			c.paint(img.getGraphics());
			try
			{
				ImageIO.write(img, "png", f);
			}
			catch (Exception e)
			{
				throw new RuntimeException(e);
			}
		});
	}

	private static void layout(Component c)
	{
		c.doLayout();
		if (c instanceof Container)
		{
			for (Component k : ((Container) c).getComponents())
			{
				layout(k);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static <T> T find(Component c, Class<T> type)
	{
		if (type.isInstance(c))
		{
			return (T) c;
		}
		if (c instanceof Container)
		{
			for (Component k : ((Container) c).getComponents())
			{
				T t = find(k, type);
				if (t != null)
				{
					return t;
				}
			}
		}
		return null;
	}
}
