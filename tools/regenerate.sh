#!/usr/bin/env bash
# Rebuild every data file from its source, then run the tests. Rerun after game updates.
# Prices alone (they change by the minute): python3 tools/gen_items.py --prices-only
set -euo pipefail
cd "$(dirname "$0")/.."
python3 tools/gen_quests.py "$@"      # Quest Helper source -> data/quests.json
python3 tools/gen_bosses.py           # Wiki Boss + Raids pages -> data/bosses.json
python3 tools/crosscheck.py --apply   # Wiki quest requirements -> data/crosscheck.md (+ Wiki-only prerequisites)
python3 tools/gen_items.py            # Wiki recipes + drops -> data/items.json, Wiki prices -> data/prices.json
node --test tests/test.js
