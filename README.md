# OSRS adventure planner

Pick a goal (a quest, diary, boss or item) and get the route to it: which quests to do and in
what order, which bosses to kill, which skill levels to train, and anything else in the way,
checked against your own account. It says *what* to do next; Quest Helper says *how*.

## Layout

| Path | What it is |
|---|---|
| `tools/gen_quests.py` | Reads Quest Helper's Java source → `data/quests.json` (quests, miniquests, diaries: prerequisites, skills, QP, combat, QP rewards) |
| `tools/gen_bosses.py` | OSRS Wiki "Boss" + "Raids" pages and Collection log → `data/bosses.json` (requirements, drops) |
| `tools/crosscheck.py` | Compares Quest Helper with the Wiki's quest requirements → `data/crosscheck.md`; `--apply` adds Wiki-only prerequisite quests |
| `tools/gen_items.py` | Wiki recipe Bucket + boss drops → `data/items.json`; Wiki real-time prices → `data/prices.json` |
| `tools/regenerate.sh` | Runs all of the above, then the tests |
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
- Quest points: Hiscores don't include them, so the page counts QP from quests known to be done
  (a minimum) unless you type your total in.

## Roadmap

1. ~~Quest requirements from Quest Helper~~ · ~~Boss and item data from the Wiki~~ · ~~Wire into the page, real Hiscores~~ · ~~Prices~~
2. Real WikiSync fixture; achievement diary task-level progress.
3. RuneLite plugin on the same data (example-plugin template, Plugin Hub rules, planner only): reads
   quest states, levels and bank from the client; RuneLite's own item prices.
4. Slayer and gear (requested): current task → where those monsters are and which locations the
   account can reach; gear from bank / budget / best-in-slot with DPS against the monster's weaknesses.
   Candidate Wiki sources: Bucket `infobox_monster` (defence stats, weaknesses, Slayer category),
   `locline` (spawn locations), `infobox_bonuses` (gear stats), `recommended_equipment` (Wiki strategy pages).
   Slayer task and bank need the plugin; the web page can only take them by paste.

## Credits and licences

- Quest requirements: [Quest Helper](https://github.com/Zoinkwiz/quest-helper), BSD 2-Clause, Copyright (c) 2020, Zoinkwiz. Its licence text is reproduced in `NOTICE`.
- Quest names and ids: [RuneLite](https://github.com/runelite/runelite), BSD 2-Clause.
- Bosses, drops, recipes, quest cross-check, prices: [Old School RuneScape Wiki](https://oldschool.runescape.wiki), CC BY-NC-SA 3.0. Generated data that comes from the Wiki carries that licence.
- Old School RuneScape is a trademark of Jagex Ltd. This project is not affiliated with Jagex.
