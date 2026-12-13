#!/usr/bin/env bash
# Rebuild every data file from its source, then run the tests. Rerun after game updates.
# Prices alone (they change by the minute): python3 tools/gen_items.py --prices-only
set -euo pipefail
cd "$(dirname "$0")/.."
python3 tools/gen_quests.py "$@"      # Quest Helper source -> data/quests.json
python3 tools/gen_bosses.py           # Wiki Boss + Raids pages -> data/bosses.json
python3 tools/crosscheck.py --apply   # Wiki quest requirements -> data/crosscheck.md (+ Wiki-only prerequisites)
python3 tools/gen_quest_rewards.py    # Wiki quest rewards -> XP each quest gives, in data/quests.json
python3 tools/gen_ca.py              # Wiki Combat Achievements -> data/combat_achievements.json
python3 tools/gen_items.py            # Wiki recipes + drops -> data/items.json, Wiki prices -> data/prices.json
python3 tools/gen_slayer.py           # Wiki Slayer task pages + monster/gear buckets -> data/slayer.json
python3 tools/gen_boss_combat.py     # Wiki monster stats + strategy gear for each boss, in data/bosses.json
python3 tools/gen_slayer_weights.py   # Wiki Slayer masters' task weights, in data/slayer.json
python3 tools/gen_diary_tasks.py      # Wiki diary pages -> data/diary_tasks.json
python3 tools/gen_training_rates.py   # Wise Old Man EHP rates -> data/training_rates.json
python3 tools/gen_boosts.py           # Wiki skill boosts you can buy -> data/boosts.json
python3 tools/gen_shop_rewards.py     # Wiki shop data: gear bought with minigame points -> data/shop_rewards.json
python3 tools/gen_slayer_rewards.py   # Wiki Slayer rewards and points per task -> data/slayer_rewards.json
python3 tools/gen_gear.py             # Wiki bonuses of recommended gear + elemental spells -> data/gear.json
python3 tools/gen_access.py           # Shortest Path routes -> what each Slayer location needs, in data/slayer.json
node tools/dump_routes.js             # web planner's routes, for the plugin's parity test
node --test tests/test.js
./gradlew test -q                     # plugin: Java planner and Slayer advisor against the same data
