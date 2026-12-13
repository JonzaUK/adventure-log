package com.adventurelog;

import com.adventurelog.data.GameData;
import com.adventurelog.plan.Account;
import com.adventurelog.plan.Planner;
import com.adventurelog.slayer.SlayerAdvisor;
import com.adventurelog.ui.AdventureLogView;
import com.adventurelog.ui.PanelActions;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JList;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.Test;
import static org.junit.Assert.assertTrue;

/**
 * Builds the pop-out window's content off-screen and saves pictures to build/preview/. In game the icons come from
 * the client; here they are the Wiki's item images (cached in build/icon-cache), or a placeholder offline.
 */
public class WindowPreviewTest
{
	private static final File CACHE = new File("build/icon-cache");
	private final Map<String, BufferedImage> icons = new HashMap<>();

	BufferedImage wikiIcon(String item)
	{
		return icons.computeIfAbsent(item, n -> {
			File f = new File(CACHE, n.replaceAll("[^A-Za-z0-9()'+-]", "_") + ".png");
			try
			{
				if (!f.exists() && !Boolean.getBoolean("offline"))
				{
					CACHE.mkdirs();
					String page = n.replace(' ', '_');
					URL u = new URL("https://oldschool.runescape.wiki/images/" + URLEncoder.encode(page, "UTF-8").replace("+", "_") + ".png");
					HttpURLConnection c = (HttpURLConnection) u.openConnection();
					c.setRequestProperty("User-Agent", "adventure-log plugin preview test (github.com/JonzaUK/adventure-log)");
					c.setConnectTimeout(5000);
					c.setReadTimeout(5000);
					if (c.getResponseCode() == 200)
					{
						try (InputStream in = c.getInputStream())
						{
							Files.copy(in, f.toPath(), StandardCopyOption.REPLACE_EXISTING);
						}
					}
				}
				if (f.exists())
				{
					BufferedImage img = ImageIO.read(f);
					if (img != null)
					{
						return img;
					}
				}
			}
			catch (Exception ignored)
			{
				// fall through to the placeholder
			}
			BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = img.createGraphics();
			g.setColor(new Color(0x6B5A40));
			g.fillRoundRect(4, 4, 24, 24, 6, 6);
			g.setColor(Color.WHITE);
			g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
			g.drawString(n.substring(0, 1), 12, 21);
			g.dispose();
			return img;
		});
	}

	@Test
	public void rendersTheWindow() throws Exception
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
		a.levels.put("Hitpoints", 75);
		a.done.add("PRIEST_IN_PERIL");
		a.done.add("DRAGON_SLAYER_I");
		a.owned.put("Abyssal whip", 1);
		a.owned.put("Dragon defender", 1);
		a.owned.put("Barrows gloves", 1);
		a.owned.put("Amulet of fury", 1);
		a.bankSeen = true;
		File dir = new File("build/preview");
		dir.mkdirs();
		PanelActions actions = new PanelActions()
		{
			public void showOnMap(String task, List<SlayerAdvisor.Place> places)
			{
			}

			public void pathTo(int x, int y, int plane)
			{
			}


			public BufferedImage itemImage(String item, Runnable onLoaded)
			{
				return wikiIcon(item);
			}

			public BufferedImage skillIcon(String skill)
			{
				return wikiIcon(skill.substring(0, 1).toUpperCase(Locale.ROOT) + skill.substring(1).toLowerCase(Locale.ROOT) + "_icon");
			}

			public void openWindow()
			{
			}
		};
		AdventureLogView[] v = new AdventureLogView[1];
		SwingUtilities.invokeAndWait(() -> {
			v[0] = new AdventureLogView(data, planner, new SlayerAdvisor(data, planner), config, PlannerTest.price, actions);
			v[0].forceRedraw = true;
			v[0].update(a, "Abyssal demons", "Catacombs of Kourend");
			v[0].selectGoal("Dragon Slayer II");
		});
		save(v[0], new File(dir, "window-route.png"));
		SwingUtilities.invokeAndWait(() -> {
			v[0].selectGoal("Ultor ring");
		});
		save(v[0], new File(dir, "window-item.png"));
		SwingUtilities.invokeAndWait(() -> v[0].selectGoal("Dragon scimitar"));
		save(v[0], new File(dir, "window-buy-locked.png"));
		SwingUtilities.invokeAndWait(() -> v[0].showTab(AdventureLogView.TAB_SLAYER));
		save(v[0], new File(dir, "window-slayer.png"));
		SwingUtilities.invokeAndWait(() -> click(v[0], "Yours"));
		save(v[0], new File(dir, "window-slayer-yours.png"));
		Account fresh = new Account();
		for (String s : Planner.SKILLS)
		{
			fresh.levels.put(s, 1);
		}
		fresh.levels.put("Hitpoints", 10);
		fresh.qp = 0;
		fresh.members = false;
		SwingUtilities.invokeAndWait(() -> {
			v[0].update(fresh, null, null);
			v[0].showTab(0);
			v[0].selectGoal("Dragon Slayer I");
		});
		save(v[0], new File(dir, "window-fresh-ds1.png"));
		SwingUtilities.invokeAndWait(() -> v[0].selectGoal("Dragon Slayer II"));
		save(v[0], new File(dir, "window-fresh-ds2-f2p.png"));
		fresh.members = true;
		SwingUtilities.invokeAndWait(() -> {
			v[0].update(fresh, null, null);
			v[0].selectGoal("Dragon Slayer II");
		});
		save(v[0], new File(dir, "window-fresh-ds2.png"));
		saveTall(v[0], new File(dir, "window-fresh-ds2-full.png"));
		assertTrue(new File(dir, "window-slayer.png").length() > 0);
	}

	/** Whether a button or label with this text is showing. */
	static boolean has(Component c, String text)
	{
		boolean[] f = {false};
		try
		{
			SwingUtilities.invokeAndWait(() -> f[0] = all(c).stream().anyMatch(x -> x instanceof AbstractButton && text.equals(((AbstractButton) x).getText())
				|| x instanceof javax.swing.JLabel && text.equals(((javax.swing.JLabel) x).getText())));
		}
		catch (Exception e)
		{
			throw new RuntimeException(e);
		}
		return f[0];
	}

	static void click(Component c, String text)
	{
		if (c instanceof AbstractButton && text.equals(((AbstractButton) c).getText()))
		{
			((AbstractButton) c).doClick();
			return;
		}
		if (c instanceof Container)
		{
			for (Component k : ((Container) c).getComponents())
			{
				click(k, text);
			}
		}
	}

	static void save(Component c, File f) throws Exception
	{
		SwingUtilities.invokeAndWait(() -> {
			c.setSize(1040, 740);
			for (int i = 0; i < 4; i++)
			{
				layout(c);
			}
			BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
			Graphics2D g = img.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			c.paint(g);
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

	/** The route page at its full height, to see everything on it. */
	static void saveTall(AdventureLogView v, File f) throws Exception
	{
		saveTall(v, f, null);
	}

	/** The scrolling page holding a label with this text (null: the first page). */
	static void saveTall(AdventureLogView v, File f, String holding) throws Exception
	{
		SwingUtilities.invokeAndWait(() -> {
			javax.swing.JScrollPane sp = null;
			for (Component c : all(v))
			{
				if (holding != null)
				{
					if (c instanceof javax.swing.JScrollPane && sp == null && all(((javax.swing.JScrollPane) c).getViewport().getView()).stream()
						.anyMatch(x -> x instanceof javax.swing.JLabel && holding.equals(((javax.swing.JLabel) x).getText())))
					{
						sp = (javax.swing.JScrollPane) c;
					}
					continue;
				}
				if (c instanceof javax.swing.JScrollPane && c.isShowing() || c instanceof javax.swing.JScrollPane && ((javax.swing.JScrollPane) c).getViewport().getView() instanceof javax.swing.JPanel
					&& ((javax.swing.JScrollPane) c).getViewport().getView().getClass().getSimpleName().equals("TrackWidth") && sp == null)
				{
					sp = (javax.swing.JScrollPane) c;
				}
			}
			Component page = sp.getViewport().getView();
			page.setSize(780, 10);
			for (int i = 0; i < 4; i++)
			{
				// text that wraps needs its width before it knows its height
				layout(page);
				page.setSize(780, page.getPreferredSize().height);
			}
			layout(page);
			BufferedImage img = new BufferedImage(page.getWidth(), page.getHeight(), BufferedImage.TYPE_INT_RGB);
			Graphics2D g = img.createGraphics();
			page.paint(g);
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

	static List<Component> all(Component c)
	{
		List<Component> out = new java.util.ArrayList<>();
		out.add(c);
		if (c instanceof Container)
		{
			for (Component k : ((Container) c).getComponents())
			{
				out.addAll(all(k));
			}
		}
		return out;
	}

	private static void layout(Component c)
	{
		c.invalidate();
		c.doLayout();
		if (c instanceof Container)
		{
			for (Component k : ((Container) c).getComponents())
			{
				layout(k);
			}
		}
	}
}
