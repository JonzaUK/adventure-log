#!/usr/bin/env python3
"""Write data/boosts.json: visible skill boosts you can buy, by skill, from the OSRS Wiki's
"Temporary skill boost/<Skill>" tables.

Kept: visible boosts from items on the Grand Exchange, so the plugin can price them. Left out: invisible
boosts (they don't count for requirements), skill capes (they need 99), and boosts that only work by
chance or that can't be bought again. A boost that grows with your level ("3-12") is stored as its lowest
and highest amounts; the plugin scales between them by level, so those are estimates."""
import datetime, json, os, re, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wiki

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SKILLS = ("Agility Attack Construction Cooking Crafting Defence Farming Firemaking Fishing Fletching Herblore Hunter "
          "Magic Mining Prayer Ranged Runecraft Slayer Smithing Strength Thieving Woodcutting").split()
NAME = re.compile(r"\{\{plinkt\|([^}|]+)|\[\[([^\]|#]+)")
AMOUNT = re.compile(r"^\+?(\d+)(?:\s*-\s*(\d+))?$")
MAX_PRICE = 1_000_000
SKIP = re.compile(r"chance|cannot be reobtained|random|special attack|\bspec\b|LevelsDrained", re.I)
# "{{SCP|Strength|link=yes}} 4 + floor(StaticLevel * 0.15)": the exact boost at a level
FORMULA = r"\{\{SCP\|%s[^}]*\}\}\s*(\d+)\s*\+\s*floor\(\s*\w*Level\s*\*\s*([\d.]+)\s*\)"


def rows(text):
    for row in text.split("\n|-")[1:]:
        cells = [c.strip() for c in re.split(r"\n\|(?!-|\})", "\n" + row.strip().split("\n|}")[0])[1:]]
        yield cells


def parse(skill, text):
    out = []
    for cells in rows(text):
        name, i = None, 0
        for i, c in enumerate(cells):
            m = NAME.search(c)
            if m and not c.startswith("[[File:"):
                name = (m.group(1) or m.group(2)).strip()
                break
        if not name or len(cells) < i + 3:
            continue
        amount, vis = cells[i + 1], cells[i + 2]
        info = " ".join(cells[i + 3:])
        m = AMOUNT.match(amount)
        if not m or vis != "Visible" or SKIP.search(info) or name.lower().endswith(" cape"):
            continue
        lo = int(m.group(1))
        hi = int(m.group(2)) if m.group(2) else lo
        if lo <= 0:
            continue
        b = {"item": name[0].upper() + name[1:], "min": lo, "max": hi}
        f = re.search(FORMULA % skill, info)
        if f:
            b["base"], b["pct"] = int(f.group(1)), float(f.group(2))
        out.append(b)
    return out


def main():
    mapping = wiki.prices("mapping")
    tradeable = {m["name"].lower(): m["name"] for m in mapping}
    # leave out boosts too dear to buy just for a requirement (the saturated heart and the like)
    latest = wiki.prices("latest")["data"]
    dear = {m["name"] for m in mapping if ((latest.get(str(m["id"])) or {}).get("high") or 0) > MAX_PRICE}
    titles = "|".join("Temporary skill boost/" + s for s in SKILLS)
    d = wiki.api(action="query", prop="revisions", rvprop="content", rvslots="main", redirects=1, titles=titles)
    boosts = {}
    for p in d["query"]["pages"].values():
        skill = p["title"].split("/")[-1]
        text = p["revisions"][0]["slots"]["main"]["*"]
        found = []
        for b in parse(skill, text):
            real = tradeable.get(b["item"].lower())
            if real and real not in dear and real not in [x["item"] for x in found]:
                b["item"] = real
                found.append(b)
        found.sort(key=lambda b: (-b["max"], b["item"]))
        boosts[skill] = found
    out = {"generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "source": {"name": "OSRS Wiki, Temporary skill boost", "url": "https://oldschool.runescape.wiki/w/Temporary_skill_boost",
                      "licence": "CC BY-NC-SA 3.0"},
           "boosts": {k: boosts[k] for k in sorted(boosts)}}
    json.dump(out, open(os.path.join(ROOT, "data", "boosts.json"), "w"), indent=0, ensure_ascii=False)
    print("wrote data/boosts.json:", {k: len(v) for k, v in out["boosts"].items()})


if __name__ == "__main__":
    main()
