#!/usr/bin/env python3
"""Add each quest's experience rewards to data/quests.json, from its {{Quest rewards}} box on the OSRS Wiki.

Only fixed rewards count: "{{SCP|Strength|18,650}} [[Strength]] experience". Rewards where you choose the
skill (Monkey Madness I, Legends' Quest), lamps and books are recorded as text in "xpChoices", since the
planner can't know where they'll go. XP given partway through a quest isn't in the rewards box.
Run after gen_quests.py.
"""
import json, os, re, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wiki
from gen_bosses import quest_index

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCP = re.compile(r"\{\{SCP\|([A-Za-z]+)\|([\d,.]+)[^}]*\}\}")
CHOICE = re.compile(r"\b(?:or|either|choice|choose|chosen|lamps?|books?|tomes?|each time|per|up to|instead|any skill)\b", re.I)
XP = re.compile(r"\b(?:experience|xp)\b", re.I)
SKILLS = {"Attack", "Strength", "Defence", "Ranged", "Prayer", "Magic", "Runecraft", "Construction", "Hitpoints", "Agility",
          "Herblore", "Thieving", "Crafting", "Fletching", "Slayer", "Hunter", "Mining", "Smithing", "Fishing", "Cooking",
          "Firemaking", "Woodcutting", "Farming", "Sailing"}


def plain(s):
    s = re.sub(r"\{\{SCP\|([A-Za-z]+)\|([\d,.]+)[^}]*\}\}", r"\2 \1", s)
    s = re.sub(r"\{\{[^{}]*\}\}", "", s)
    s = re.sub(r"\[\[(?:[^\]|]*\|)?([^\]]*)\]\]", r"\1", s)
    s = re.sub(r"'''?", "", s)
    return re.sub(r"\s+", " ", s).strip(" *:")


def rewards(text):
    """(fixed XP by skill, choice texts) from a quest page's {{Quest rewards}} box."""
    m = re.search(r"\|\s*rewards\s*=(.*?)(?:\n\|\s*\w+\s*=|\n\}\})", text, re.S)
    if not m:
        return None, []
    xp, choices = {}, []
    lines = m.group(1).split("\n")
    in_choice = False
    for line in lines:
        depth = len(line) - len(line.lstrip("*"))
        if depth <= 1:
            in_choice = False
        hits = [(s, float(n.replace(",", ""))) for s, n in SCP.findall(line)]
        words = plain(line)
        main_words = re.sub(r"\([^()]*\)", "", words)  # asides: "(an additional 50 experience if ... instead)"
        if CHOICE.search(main_words) and (hits or XP.search(words)):
            choices.append(plain(line))
            in_choice = depth <= 1  # its sub-bullets are the options
            continue
        if in_choice or not hits or not XP.search(line):
            continue
        for s, n in hits:
            if s in SKILLS:
                xp[s] = round(xp.get(s, 0) + n, 1)
    return xp, choices


def titles(qs):
    """Wiki page title for each quest; subquests (Recipe for Disaster) have their own sub-pages."""
    inv = {}
    for name, k in quest_index(qs).items():
        inv.setdefault(k, []).append(name)
    sub = {}
    for parent in {n.split("/")[0] for names in inv.values() for n in names if "/" in n}:
        d = wiki.api(action="query", list="prefixsearch", pssearch=parent[0].upper() + parent[1:] + "/", pslimit=100)
        for p in d["query"]["prefixsearch"]:
            sub[p["title"].lower()] = p["title"]
    out = {}
    for k, v in qs.items():
        if v.get("hidden") or v["kind"] == "diary":
            continue
        t = next((sub[n] for n in inv.get(k, []) if n in sub), None)
        out[k] = t or v.get("gameName") or v["name"]
    return out


def main():
    path = os.path.join(ROOT, "data", "quests.json")
    data = json.load(open(path))
    qs = data["quests"]
    pages = list(titles(qs).items())
    found = 0
    for i in range(0, len(pages), 50):
        batch = pages[i:i + 50]
        d = wiki.api(action="query", prop="revisions", rvprop="content", rvslots="main", redirects=1, titles="|".join(t for _, t in batch))
        back = {r["to"]: r["from"] for r in d["query"].get("redirects", [])}
        norm = {r["to"]: r["from"] for r in d["query"].get("normalized", [])}
        by_title = {t: k for k, t in batch}
        for page in d["query"]["pages"].values():
            if "revisions" not in page:
                continue
            t = back.get(page["title"], page["title"])
            key = by_title.get(norm.get(t, t))
            if not key:
                continue
            xp, choices = rewards(page["revisions"][0]["slots"]["main"]["*"])
            q = qs[key]
            q.pop("xpReward", None)
            q.pop("xpChoices", None)
            if xp:
                q["xpReward"] = xp
                found += 1
            if choices:
                q["xpChoices"] = choices
    data["source"]["xpRewards"] = {"name": "Old School RuneScape Wiki: each quest's rewards", "licence": "CC BY-NC-SA 3.0"}
    json.dump(data, open(path, "w"), indent=1, ensure_ascii=False)
    print(f"added XP rewards to data/quests.json: {found} quests with fixed XP, "
          f"{sum(1 for q in qs.values() if q.get('xpChoices'))} with a choice of skill or a lamp")


if __name__ == "__main__":
    main()
