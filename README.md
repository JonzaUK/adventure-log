# Adventure Log

![Adventure Log preview](docs/screenshots/adventure-log-preview.png)

*Sample account; pictures drawn outside the game by `ShowcaseTest` (`./gradlew test --tests "*ShowcaseTest*"`, saved to `build/showcase/`).*

Pick a goal (a quest, diary, boss or item) and get the route to it: which quests to do and in
what order, which bosses to kill, which skill levels to train, and anything else in the way,
checked against your own account. It says *what* to do next; Quest Helper says *how*.

It also covers Slayer: for your current task it shows where the monsters are and which of those
places your account can reach, which combat style suits them, and gear for that style from your
bank, within a budget, or best in slot.

There are two front ends on the same generated data:

- **RuneLite plugin** (the main one): reads quest states, levels, your Slayer task and your bank
  straight from the client. Source in `src/`.
- **Web page** (`web/`): the same planner, with levels from Hiscores or WikiSync pasted in.

## Running the plugin

You need Java 11 or newer. From the repo root:

```
./gradlew run
```

This starts a RuneLite client with the plugin loaded. To log in with a Jagex account, follow
RuneLite's guide: https://github.com/runelite/runelite/wiki/Using-Jagex-Accounts

The **Adventure Log** button in the sidebar opens two tabs:

- **Goals**: search a quest, diary, boss or item and get the way there as one numbered list, "Step by
  step". Quests come first, as soon as you can do them, so their XP comes before any training: on a
  fresh account Waterfall Quest takes Attack and Strength from 1 to 30, so you never train those to 30
  by hand. A "Train" step appears only where no quest left can be done without more levels; it picks the
  quest that needs the least training and trains only the gap left after the quests before it. Fitted
  into the same list:
  - quests for quest points, when the goal needs more than you'll have (the most quest points for the
    least effort; free quests only on a free-to-play account);
  - quests off the route whose XP rewards save training ("saves training"), dropped again if they would
    need training beyond what the goal needs anyway.
  The "Levels to reach" tiles split each level into what you train yourself and what quests give. XP
  comes from each quest's fixed rewards on the Wiki and your exact XP from the client. Lamps, tomes and
  rewards where you pick the skill (Legends' Quest, Dragon Slayer II's, the museum lamps) are spent as
  the "Lamp XP" setting says: where they save the most training (the allowed skill with the most XP
  still to go), in a skill you choose, or not at all; a lamp with a level floor no skill has reached yet
  is kept for later. A combat level requirement becomes a training step naming the skills: melee,
  ranged or magic, whichever needs the least XP, counting levels the goal needs anyway as nearly free
  and the Hitpoints XP that combat training gives. The list is worked out again whenever you level up,
  finish a quest or change a setting.
- **Achievement diaries** count as done once every task is done (RuneLite's diary-complete varbits),
  even before the reward is claimed; the planner then reminds you to claim it.
- **Closest goals**: the window's "Closest" filter lists the goals nearest to done for your account:
  quests and diaries you can do now first, then the rest by quests left and levels to train. Done
  goals, and items or bosses you can already get, are left out. The sidebar shows the top few when no
  goal is picked.
- **Suggested**: with no goal in mind, the window's "Suggested" filter (and the sidebar, when no goal
  is picked) lists what opens the most for your account: quests and diaries that many other quests,
  diaries and bosses need, and gear that many Slayer tasks and bosses recommend, weighed against how
  far away each is. Worked out from the data, not a hand-made list.
- **Progress log**: the quests, diaries and levels you finish, by day, with this week's totals and how
  each goal moved. Kept in your RuneLite settings for that account; progress made elsewhere shows up
  the next time you log in with the plugin.
- **My goals**: add any number of goals ("+ Add to my goals") and pick "★ My goals" to plan them as one
  route. Quests and levels they share are done once, in one order, and each goal's last step is marked
  "goal done". The on-screen box follows the combined route when it's the goal you picked last.
- **On screen**: a small box (Alt + drag to move) follows the goal you last picked in the sidebar or
  window: the next quest, or what to train with a live XP bar per skill. When you finish the step it
  shows, a notification says what's next. Both can be turned off in the settings.
- **Slayer**: follows your current task (or pick any task). Open your bank once so your own gear can
  be included; the plugin remembers it between sessions. Set the gear budget in the plugin's settings.
  The task's locations are marked on the world map (green: you can get there, red: locked, grey:
  not known), with the area Konar picked starred. "Show path" hands the spot to the
  [Shortest Path](https://github.com/Skretzo/shortest-path) plugin if you have it installed.

**Open in window** (top of the sidebar) opens the same planner in its own, larger window, with item
and skill icons from the game. The Route planner tab has the prototype's goal filters (All, Quests, Bosses, Items, Diaries) with a Ready or
Locked mark on each goal, a summary of quests left, levels to train and how far along you are, the
"buy it on the Grand Exchange" shortcut for items (saying what you still need to wear it), the next step, level tiles, the quests in
order and the items with their icons and prices. The Slayer tab shows an equipment-screen view of the
suggested set: switch between **Yours**, **Budget** and **Best**, hover a slot for its price and what
it needs, and compare the three sets' DPS side by side. Pictures: `./gradlew test` saves them to
`build/preview/` (the test uses the Wiki's item images in place of the game's).

## Layout

| Path | What it is |
|---|---|
| `tools/gen_quests.py` | Reads Quest Helper's Java source → `data/quests.json` (quests, miniquests, diaries: prerequisites, skills, QP, combat, QP rewards) |
| `tools/gen_bosses.py` | OSRS Wiki "Boss" + "Raids" pages and Collection log → `data/bosses.json` (requirements, drops) |
| `tools/crosscheck.py` | Compares Quest Helper with the Wiki's quest requirements → `data/crosscheck.md`; `--apply` adds Wiki-only prerequisite quests |
| `tools/gen_quest_rewards.py` | Each quest's rewards box on the Wiki → the experience it gives (`xpReward`), and choose-a-skill rewards and lamps as text (`xpChoices`), added to `data/quests.json` |
| `tools/gen_items.py` | Wiki recipe Bucket + boss drops → `data/items.json`; Wiki real-time prices → `data/prices.json` |
| `tools/gen_slayer.py` | Wiki Slayer task pages + `infobox_monster` / `recommended_equipment` buckets → `data/slayer.json` (task requirements, monsters, locations with map pins, ranked gear per style) |
| `tools/gen_gear.py` | Wiki `infobox_bonuses` for every recommended gear item, and the elemental combat spells → `data/gear.json` |
| `tools/gamevals.py` | RuneLite's game variable ids, used to read diary and miniquest completion and to map route gates to quests |
| `tools/gen_access.py` | Shortest Path's map and transport data → what each Slayer location needs to reach it, added to `data/slayer.json` |
| `tools/access_fixes.tsv` | The few quest gates Shortest Path's tables leave out (hand-kept, each with its Wiki source) |
| `tools/dump_routes.js` | The web planner's route for every quest, so the plugin's Java planner can be tested against it |
| `tools/regenerate.sh` | Runs all of the above, then the web and plugin tests |
| `src/` | The RuneLite plugin: `plan/Planner.java` (port of `planner.js`), `slayer/SlayerAdvisor.java`, `ui/AdventureLogPanel.java`. The JSON in `data/` is bundled at build time |
| `web/planner.js` | The route planner (pure JS; used by the page and the tests) |
| `web/account.js` | Hiscores / WikiSync parsers, boss kill → quest inference |
| `web/index.html` | The page. Serve `web/` with `data/` beside it (`web/data` is a symlink) |
| `tests/` | `node --test tests/test.js`; fixtures include a real Hiscores response |

Rebuild everything after a game update: `./tools/regenerate.sh`. Prices only: `python3 tools/gen_items.py --prices-only`.
Set `PLANNER_UA` to add contact details to the User-Agent sent to the Wiki, as the Wiki asks.

## How planning works

Every goal is a list of requirement nodes (`quest`, `skill`, `qp`, `combat`, `kudos`, `boss`, `obtain`,
`any`, `all`, `other`). The planner walks them depth-first, skips what the account has done
(and everything a done quest implies), orders quests prerequisites-first, keeps the highest level
asked for each skill, and picks the closest-to-done option inside each `any`. Items expand to their
Wiki recipe; materials that drop from a boss route through that boss; other tradeable materials are
bought. "Next step" is the first quest on the route whose requirements are all met.

## Slayer: locations and gear

- **Locations** come from each task's Wiki page (its Locations table), or from the monsters' own pages
  when the task page has none.
- **Access**: Shortest Path's map gives the walkable areas and its transport tables give the doors,
  shortcuts, boats, spells and networks (fairy rings, spirit trees, gliders) between them, each with
  the quests and levels it needs. A search from Lumbridge keeps, for every area, the smallest sets of
  requirements that get you there. A location is *open* if your account meets one of its sets.
  Item teleports are left out (what an item needs is not in the tables), and item costs such as
  coins are ignored: they make travel quicker, they rarely open new places.
- **Style**: the one the monster's defence is lowest against, worked out as a defence roll,
  (level + 9) × (bonus + 64), with Magic defended by the monster's Magic level. Elemental weakness is shown.
- **Gear**: the Wiki's recommended-equipment rankings for that style. *Yours* is the best-ranked item
  you own, or, when you own nothing on the list for a slot, your best owned item for it by its
  bonuses ("best by stats"); *Budget* spends your budget slot by slot, weapon first, on the
  best-ranked item you can afford, never on one with less offence than what you have, and falls back
  to your own set if the result would hit less hard; *Best* is the top of the ranking. Gear you lack the levels to wear is left out of *Yours*
  and *Budget*, and *Best* says what it needs. Level requirements are read in the client from the
  game's own item data (its `statreq` item params). Quest requirements come from two Wiki sources,
  merged by `gen_gear.py`: each quest's rewards box ("Ability to buy and wield the [[Dragon scimitar]]",
  "The ability to equip a [[rune platebody]]"; a link to a group such as [[ancient rings]] counts for
  the items in that page's Grand Exchange table), and the opening paragraph of each recommended item's
  page ("requires completion of the [[Hard Western Provinces Diary]] to wield"). 39 items so far. For an untradeable item you don't
  own, its route (boss drop, recipe) adds the quests that lead to it. Items you already own are only
  checked for levels.
- **Upgrades**: every item in the gear data is tried in its slot in place of yours, and the one that
  adds the most DPS on the task is listed for each slot, with its price (or the quest that gives it)
  and anything you still need to wear it. Upgrades within your gear budget come first.
- **DPS**: the plugin's own engine (`dps/DpsEngine.java`), written from the formulas on the Wiki's
  combat pages (not the Wiki calculator's GPL code). It counts your levels, a combat potion and the
  best offensive prayer you have (Piety needs King's Ransom; Rigour and Augury once unlocked; both can
  be turned off in the settings), the better of the attack styles, and the strongest standard spell
  you can cast. Effects counted: Slayer helmet / black mask, salve amulets, void, dragon hunter lance
  and crossbow, arclight, keris, obsidian, inquisitor's, crystal armour, the twisted bow, powered
  staves (tridents, sanguinesti, Tumeken's shadow) and elemental weaknesses. Special attacks and bolt
  effects aren't. Each set shows DPS, max hit, accuracy and a rough time per kill, all inside the
  plugin: there's no link out to the Wiki calculator, and nothing is sent anywhere.
- **Elemental weakness**: the strongest standard spell of that element your Magic level allows, and the next one up.
- **Diaries and miniquests** not in RuneLite's quest list are read from the game variable Quest Helper
  uses for each, resolved to ids from RuneLite's gameval tables.

## Data notes and known gaps

- Quest Helper and the Wiki agree exactly on 161 of 214 quests; the rest are listed in
  `data/crosscheck.md` for review. Wiki-only prerequisite quests (18 edges, e.g. the Recipe for
  Disaster sub-quests) are merged in, marked `"from": "wiki"`. Level differences are not merged:
  most are alternatives the two sources model differently.
- Two hand-kept rules in `planner.js`: Herblore needs Druidic Ritual, Runecraft needs Rune Mysteries.
- Nex needs The Frozen Door, which Quest Helper doesn't cover; it shows as a text requirement.
- WikiSync: the parser follows the format the Wiki's own reader uses
  (`MediaWiki:Gadget-wikisync-core.js`), tested on a synthetic sample. The test account has no
  WikiSync data yet; replace `tests/fixtures/wikisync_format_sample.json` with a real response once it syncs.
- Slayer access: about 1 in 7 locations (155 of 1,079) can't be judged (shown as "access not known"), mostly
  dungeons Shortest Path has no entrance for (e.g. Karuulm Slayer Dungeon, Waterbirth Island
  Dungeon). Where a Wiki map pin has no floor or sits in a pen, access is judged from the nearest
  spot the route data reaches and marked as such. Shortest Path's tables miss a few quest gates;
  the ones found so far are in `tools/access_fixes.tsv`.
- Slayer gear: the Wiki has recommended-equipment tables for 40 of the 91 tasks. Quest requirements
  for wearing gear are found only where a quest's rewards or the item's page state them in a
  recognisable sentence, so some may be missed. Quests needed to *use* rather than wear something
  (Ancient Magicks for Desert Treasure I) aren't covered. The web page doesn't check wear
  requirements; the plugin does. 72 of the 593 recommended items (mostly
  generic names such as "Barrows equipment") have no bonuses table and count as zero in the DPS.
- Quest points: Hiscores don't include them, so the page counts QP from quests known to be done
  (a minimum) unless you type your total in.

## Roadmap

1. ~~Quest requirements from Quest Helper~~ · ~~Boss and item data from the Wiki~~ · ~~Wire into the page, real Hiscores~~ · ~~Prices~~
2. Real WikiSync fixture; achievement diary task-level progress.
3. ~~RuneLite plugin on the same data~~ (first version; needs in-game testing).
4. ~~Slayer: task locations, access, style and gear~~ (first version).
5. ~~Diary completion in the plugin; world map markers; Shortest Path hand-off; gear set comparison~~.
6. ~~Equipment level requirements; DPS per set~~.
7. ~~Quest requirements for gear; DPS calculator opens on the monster~~.
8. ~~Opt-in gear hand-off to the DPS calculator~~, later removed: the plugin has its own DPS engine and makes no network calls.
9. ~~Several goals planned together~~.
10. ~~Quest reward items as goals~~ (e.g. Barrows gloves → Recipe for Disaster, Ectophial → Ghosts Ahoy).
11. ~~Our own DPS engine~~ (prayers, potions, styles, common set and weapon effects).
12. ~~Gear upgrades~~ (per slot, by DPS on the task, split by your budget).
13. ~~Closest goals~~ (the "Closest" filter in the window; the sidebar lists them when no goal is picked).
14. ~~Bosses and items as steps~~ (after the quests and training they need; the on-screen box shows them too).
15. ~~Ironman routes~~ (nothing from the Grand Exchange: materials are made, dropped or gathered; gear
   upgrades only from drops, recipes and quests).
16. ~~Plugin Hub check~~ (see `docs/plugin-hub.md`); goals saved per account. Next: testing in the game, then submitting.
17. ~~Copy steps as text~~; ~~a notification when a goal on your list becomes ready~~.
18. ~~Bigger goals~~: the quest point cape and achievement diary cape as one route each, and Combat
   Achievement tiers (points from the game, and the tasks to do next, monsters you can fight first).
19. ~~Boss tab~~ in the window: the boss's stats, gear sets with DPS and kill time (off task), and
   upgrades, from each boss's Wiki strategy page (tools/gen_boss_combat.py).
20. ~~Slayer block and skip advice~~ per master, from the Wiki's task weights and your gear's DPS;
   ~~what each diary task still needs~~ (levels, quests, combat); ~~training time estimates~~ at Wise
   Old Man's efficient rates.
21. ~~Boosts~~ for quest level requirements (cheap tradeable boosts from the Wiki); ~~skill level goals~~
   ("70 agility"); ~~minigame reward gear as goals~~ (Graceful, Void, ...: tools/gen_shop_rewards.py);
   ~~what to buy with a budget~~; ~~Slayer points~~ (tools/gen_slayer_rewards.py); ~~progress log~~;
   ~~suggestions~~ (the "Suggested" filter: quests many goals need, gear many setups use).
22. Later: special weapon effects in the DPS; a Slayer tab on the web page; send the missing dungeon
   entrances and quest gates upstream to Shortest Path.

## Credits and licences

- Quest requirements: [Quest Helper](https://github.com/Zoinkwiz/quest-helper), BSD 2-Clause, Copyright (c) 2020, Zoinkwiz. Its licence text is reproduced in `NOTICE`.
- Slayer location access: [Shortest Path](https://github.com/Skretzo/shortest-path) by Skretzo and contributors, BSD 2-Clause.
- Training rates: [Wise Old Man](https://github.com/wise-old-man/wise-old-man) efficient hours played (EHP) rates, MIT, Copyright (c) 2020 Ruben Amendoeira. Its licence text is in `NOTICE`.
- Plugin template: [RuneLite example-plugin](https://github.com/runelite/example-plugin).
- Quest names and ids: [RuneLite](https://github.com/runelite/runelite), BSD 2-Clause.
- Bosses, drops, recipes, Slayer tasks, monsters, locations, recommended gear, quest cross-check, prices: [Old School RuneScape Wiki](https://oldschool.runescape.wiki), CC BY-NC-SA 3.0. Generated data that comes from the Wiki carries that licence.
- Old School RuneScape is a trademark of Jagex Ltd. This project is not affiliated with Jagex.

This project's own code is BSD 2-Clause licensed (`LICENSE`).
