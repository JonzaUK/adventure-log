#!/usr/bin/env python3
"""Add each quest's experience rewards to data/quests.json, from its {{Quest rewards}} box on the OSRS Wiki.

Fixed rewards ("{{SCP|Strength|18,650}} [[Strength]] experience") go in "xpReward". Lamps, tomes and
rewards where you pick the skill go in "lamps" as {count, xp, skills, minLevel, text}, for the planner to
spend where they save the most training (or not at all, per the plugin's setting). Rewards that are not
one simple choice (Monkey Madness I's packages, lamps split over named skills) stay as text in "xpChoices". XP given partway through a quest isn't in the rewards box.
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


LINK = re.compile(r"\[\[([^\]|#]+)(?:#[^\]|]*)?(?:\|[^\]]*)?\]\]")
# a reward line that only mentions an item, rather than giving it or letting you buy it
NOT_GIVEN = re.compile(r"experience|Nightmare Zone|\bwield|\bwear\b|\bequip|ability to (?:use|craft|create|reforge|teleport|charge|have|make|turn|go|kill|do|upgrade|unlock|speak)"
                       r"|teleport|drop from|\bsell\b|recharge|added to|turns? into|special attack", re.I)
BUY = re.compile(r"\b(?:buy|purchase|chest|shop)", re.I)


# for items that aren't worn the line must be about the item itself ("*The [[Ectophial]], which ..."),
# and lamps, money and quest paperwork aren't goals
SUBJECT = re.compile(r"^\*+\s*(?:(?:a|an|the|your own|your)\s+)?\[\[([^\]|#]+)", re.I)
CONDITIONAL = re.compile(r"if (?:not|you did not|kept|the player d)|only if|chance|containing", re.I)
NOT_A_GOAL = re.compile(r"lamp|tome of|\bnotes?\b|coins|certificate|note ?book|parchment|\bkey\b|bones|schematic|signet|talisman|meat|potion|kitten|cat$"
                        r"|history|present|seed pack|scroll box|torch", re.I)


def reward_links(text):
    """[(item page, line, the line's own subject)] for links on reward lines."""
    m = re.search(r"\|\s*rewards\s*=(.*?)(?:\n\|\s*\w+\s*=|\n\}\})", text, re.S)
    if not m:
        return []
    out = []
    for line in m.group(1).split("Unlocks:")[0].split("\n"):
        sm = SUBJECT.match(line.strip())
        subject = sm.group(1).strip() if sm else None
        subject = subject[0].upper() + subject[1:] if subject else None
        for l in LINK.findall(line):
            l = l.strip()
            out.append((l[0].upper() + l[1:], line, subject))
    return out


def reward_items(found):
    """Untradeable items a quest gives or lets you buy: wearable ones from any line that gives them,
    others only when the line is about the item itself."""
    names = sorted({n for links in found.values() for n, _, _ in links})
    wearable, items = set(), set()
    for i in range(0, len(names), 40):
        cond = ",".join("{'page_name','%s'}" % n.replace("'", "\\'") for n in names[i:i + 40])
        for r in wiki.bucket(f"bucket('infobox_bonuses').select('page_name').where(bucket.Or({cond})).limit(500).run()"):
            wearable.add(r["page_name"])
        for r in wiki.bucket(f"bucket('infobox_item').select('page_name').where(bucket.Or({cond})).limit(500).run()"):
            items.add(r["page_name"])
    tradeable = {m["name"].lower() for m in wiki.prices("mapping")}
    out = {}
    for key, links in found.items():
        picked = []
        for n, line, subject in links:
            if n.lower() in tradeable or n in [x["name"] for x in picked]:
                continue
            worn_ok = n in wearable and not NOT_GIVEN.search(line)
            other_ok = (n in items and n not in wearable and subject == n and not CONDITIONAL.search(line)
                        and not NOT_A_GOAL.search(n))
            if worn_ok or other_ok:
                picked.append({"name": n, "how": "buy" if BUY.search(line) else "reward", "text": plain(line)})
        if picked:
            out[key] = picked
    return out


COMBAT = ["Attack", "Strength", "Defence", "Hitpoints", "Ranged", "Magic"]
COUNT = {"a": 1, "an": 1, "one": 1, "two": 2, "three": 3, "four": 4, "five": 5, "six": 6}
NUM = r"(\d+|a|an|one|two|three|four|five|six)"


def lamp(text):
    """A lamp or choice reward as {count, xp, skills, minLevel}, or None when it isn't one simple choice.

    "2 antique lamps giving 1,000 XP each in any combat skill, including Prayer" -> 2 x 1,000 in the six
    combat skills and Prayer. Rewards that split XP over named skills, offer one package or another
    (Monkey Madness I), or come from something other than a lamp or book (Enlightened Journey's routes),
    stay as text."""
    t = re.sub(r"\([^()]*\)", "", text)
    if re.search(r"\bOR\b|total of|routes?\b|flown", t):
        return None
    amounts = re.findall(r"(\d{1,3}(?:,\d{3})+|\d+)\s*(?:overall\s+)?(?:xp|experience)\b", t, re.I)
    if not amounts:  # the whole reward in brackets: "Blessed lamp (5,000 Overall experience in a chosen skill ...)"
        t = text
        amounts = re.findall(r"(\d{1,3}(?:,\d{3})+|\d+)\s*(?:overall\s+)?(?:xp|experience)\b", t, re.I)
    if len(set(amounts)) != 1:
        return None
    xp = int(amounts[0].replace(",", ""))
    if xp < 100:
        return None
    count = 1
    for pat in (NUM + r"\s*x\s", NUM + r"x\s", NUM + r"\s+(?:antique |magic |ancient |experience |bankable |blessed )*(?:lamps|tomes|books)",
                r"each in " + NUM + r" skills", r"to any " + NUM + r" skills", r"choice of " + NUM + r" skills",
                r"utilised " + NUM + r" times", r"(?i)(two|three|four) (?:antique |magic |ancient )*lamps"):
        m = re.search(pat, t, re.I)
        if m:
            w = m.group(1).lower()
            count = int(w) if w.isdigit() else COUNT[w]
            break
    lower = t.lower()
    named = [s for s in SKILLS if re.search(r"\b" + s + r"\b", t)]
    limited = re.search(r"limited to ([^)]*)", text)
    if limited:  # "(limited to Attack, Defence, ... Thieving)"
        named = [s for s in SKILLS if re.search(r"\b" + s + r"\b", limited.group(1))]
    if "combat skill" in lower:
        skills = list(COMBAT) + (["Prayer"] if "including prayer" in lower else [])
        m = re.search(r"apart from ([A-Za-z ,]+?)(?:\.|$)", t)
        if m:
            skills = [s for s in skills if s not in m.group(1)] + []
            skills = [s for s in skills + ["Prayer"] if s not in m.group(1)]
            skills = list(dict.fromkeys(skills))
    elif len(named) >= 2:
        skills = sorted(named, key=list(SKILLS_ORDER).index)
    elif re.search(r"any skill|skills? of (?:the player's|your) choice|skills? of the player's choosing|choosing|chosen skill|any three skills|any skill", lower):
        skills = ["any"]
    else:
        return None
    m = re.search(r"(?:level|over|above)\s+(\d+)|(\d+)\s+or (?:above|over|higher)", text)
    min_level = int(m.group(1) or m.group(2)) if m else 1
    return {"count": count, "xp": xp, "skills": skills, "minLevel": min_level}


SKILLS_ORDER = ["Attack", "Strength", "Defence", "Ranged", "Prayer", "Magic", "Runecraft", "Construction", "Hitpoints", "Agility",
                "Herblore", "Thieving", "Crafting", "Fletching", "Slayer", "Hunter", "Mining", "Smithing", "Fishing", "Cooking",
                "Firemaking", "Woodcutting", "Farming", "Sailing"]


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
    found_items = {}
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
            text = page["revisions"][0]["slots"]["main"]["*"]
            found_items[key] = reward_links(text)
            xp, choices = rewards(text)
            q = qs[key]
            q.pop("length", None)
            ln = re.search(r"\|\s*length\s*=\s*([^\n|}]+)", text)
            if ln and plain(ln.group(1)).strip():
                q["length"] = plain(ln.group(1)).strip()
            q.pop("xpReward", None)
            q.pop("xpChoices", None)
            q.pop("lamps", None)
            if xp:
                q["xpReward"] = xp
                found += 1
            lamps = []
            for c in choices:
                lp = lamp(c)
                if lp:
                    lp["text"] = c
                    lamps.append(lp)
            rest = [c for c in choices if not lamp(c)]
            if lamps:
                q["lamps"] = lamps
            if rest:
                q["xpChoices"] = rest
    items = reward_items(found_items)
    for k, q in qs.items():
        q.pop("rewardItems", None)
        if k in items:
            q["rewardItems"] = items[k]
    data["source"]["xpRewards"] = {"name": "Old School RuneScape Wiki: each quest's rewards", "licence": "CC BY-NC-SA 3.0"}
    json.dump(data, open(path, "w"), indent=1, ensure_ascii=False)
    print(f"added XP rewards to data/quests.json: {found} quests with fixed XP, "
          f"{sum(1 for q in qs.values() if q.get('lamps'))} with lamps or choice rewards the planner can spend, "
          f"{sum(1 for q in qs.values() if q.get('xpChoices'))} with rewards left as text, "
          f"{sum(len(v) for v in items.values())} reward items from {len(items)} quests")


if __name__ == "__main__":
    main()
