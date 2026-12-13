#!/usr/bin/env python3
"""Generate data/bosses.json from the OSRS Wiki.

Sources (all live Wiki data, CC BY-NC-SA 3.0):
  - "Boss" page: the boss tables' Requirements and Collection log columns.
  - Bucket "infobox_monster": Slayer level, as a cross-check.
  - MediaWiki:Gadget-wikisync-core.js: the Wiki's own map of in-game quest names to
    Wiki page names, used to link Wiki quest links to data/quests.json.
Requires data/quests.json (run gen_quests.py first).
"""
import json, os, re, sys, datetime
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wiki

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SKILLS = {"Attack", "Strength", "Defence", "Ranged", "Prayer", "Magic", "Runecraft", "Construction", "Hitpoints", "Agility", "Herblore",
          "Thieving", "Crafting", "Fletching", "Slayer", "Hunter", "Mining", "Smithing", "Fishing", "Cooking", "Firemaking", "Woodcutting",
          "Farming", "Sailing"}

def quest_index(quests):
    """Wiki page name / in-game name (lower-case) -> quests.json key."""
    idx = {}
    for k, q in quests.items():
        if q.get("hidden"): continue
        idx[q["name"].lower()] = k
        if q.get("gameName"): idx[q["gameName"].lower()] = k
    gadget = wiki.raw("MediaWiki:Gadget-wikisync-core.js")
    block = re.search(r"questCorrections\s*=\s*\{(.*?)\}", gadget, re.S).group(1)
    for api_name, wiki_name in re.findall(r'"([^"]+)"\s*:\s*"([^"]+)"', block):
        if api_name.lower() in idx: idx[wiki_name.lower()] = idx[api_name.lower()]
    for k, q in quests.items():  # "Desert Easy Diary" <- "Easy Desert Diary"
        if q["kind"] == "diary":
            region, tier = q["name"][:-6].rsplit(" ", 1)
            idx[f"{tier} {region} diary".lower()] = k
    return idx

def strip(s):
    s = re.sub(r"\{\{efn\|(?:[^{}]|\{\{[^{}]*\}\})*\}\}", "", s, flags=re.I)  # footnotes
    s = re.sub(r"<ref[^>]*/>|<ref.*?</ref>", "", s, flags=re.S)
    return s.strip()

def plain(s):
    s = re.sub(r"\[\[(?:[^|\]]*\|)?([^\]]*)\]\]", r"\1", s)
    s = re.sub(r"\{\{plink\|([^|}]*)[^}]*\}\}", r"\1", s, flags=re.I)
    s = re.sub(r"\{\{SCP\|([^|}]*)(?:\|(\d+))?[^}]*\}\}", lambda m: f"{m.group(2)} {m.group(1)}" if m.group(2) else "", s, flags=re.I)
    return re.sub(r"\s+", " ", re.sub(r"<[^>]+>|'''?", "", s)).strip()

def atom(text, qidx, problems, where):
    """One requirement, e.g. '{{SCP|Quest}} [[Regicide]]' or '{{SCP|Slayer|95|link=yes}}'."""
    t = text.strip().rstrip(",").strip()
    if not t or re.fullmatch(r"\{\{NA\}\}", t, re.I): return None
    note = None
    m = re.search(r"\(([^)]*)\)\s*$", t)
    if m: note = m.group(1); t = t[:m.start()].strip()
    m = re.fullmatch(r"\{\{SCP\|(quest|diary)\}\}\s*\[\[([^|\]]+)(?:\|([^\]]+))?\]\]", t, re.I)
    if m:
        target = (m.group(3) if m.group(1).lower() == "diary" else m.group(2)).strip()
        key = qidx.get(target.lower())
        if not key:
            problems.append(f"{where}: unknown {m.group(1).lower()} '{target}'")
            return {"type": "other", "text": plain(text)}
        r = {"type": "quest", "quest": key}
        if note and "partial" in note.lower(): r["state"] = "started"
        elif note: r["qualifier"] = note  # e.g. "demonic": applies to a variant only
        return r
    m = re.fullmatch(r"\{\{SCP\|([A-Za-z]+)\|(\d+)[^}]*\}\}", t, re.I)
    if m:
        s = m.group(1).title()
        if s == "Combat": return {"type": "combat", "level": int(m.group(2)), "soft": True}  # Slayer masters can ignore it
        if s in SKILLS: return {"type": "skill", "skill": s, "level": int(m.group(2))}
    m = re.fullmatch(r"\{\{plink\|([^|}]+)[^}]*\}\}(?:\s*\(x(\d+)\))?", t, re.I)
    if m:
        r = {"type": "item", "item": m.group(1).strip(), "text": plain(text)}
        if m.group(2): r["qty"] = int(m.group(2))
        if note and "first time" in note.lower(): r["firstTimeOnly"] = True
        return r
    if re.search(r"slayer task", t, re.I):
        return {"type": "task", "text": plain(t) + (f" ({note})" if note else "")}
    return {"type": "other", "text": plain(text)}

def parse_requirements(cell, qidx, problems, where):
    """A requirements cell -> list of requirement nodes. Lines are AND-ed unless joined by 'or'."""
    lines = [l.strip() for l in re.split(r"<br\s*/?>", strip(cell)) if l.strip()]
    joined = []  # a line ending in "and" continues on the next line
    for l in lines:
        if joined and re.search(r"\band\s*$", joined[-1]): joined[-1] += " " + l
        else: joined.append(l)
    groups, cur = [], []  # consecutive lines ending in "or" form one OR group
    for l in joined:
        cur.append(re.sub(r",?\s+or\s*$", "", l))
        if not re.search(r"\bor\s*$", l): groups.append(cur); cur = []
    if cur: groups.append(cur)
    out = []
    for g in groups:
        alts = []
        for line in g:
            for part in ([line] if re.search(r"slayer task", line, re.I) else re.split(r"\s+or\s+", line)):  # "X or Y" inside one line
                ands = [a for a in (atom(x, qidx, problems, where) for x in re.split(r"\s+and\s*$|\s+and\s+", part)) if a]
                if ands: alts.append(ands[0] if len(ands) == 1 else {"type": "all", "of": ands})
        if len(alts) == 1: out.append(alts[0])
        elif alts: out.append({"type": "any", "of": alts, "text": " or ".join(plain(x) for x in g)})
    return out

def collection_log():
    """Section title -> item names, from the Wiki's Collection log page."""
    out = {}
    for m in re.finditer(r"^===\s*(.+?)\s*===\s*$(.*?)(?=^==)", wiki.raw("Collection log") + "\n==", re.M | re.S):
        out[m.group(1)] = re.findall(r"\{\{plink\|([^|}]+)", m.group(2), re.I)
    return out

def main():
    quests = json.load(open(os.path.join(ROOT, "data", "quests.json")))["quests"]
    qidx = quest_index(quests)
    problems, bosses = [], {}
    clog = collection_log()
    for page in ("Boss", "Raids"):
      src = wiki.raw(page)
      for table in re.findall(r"\n\{\|.*?\n\|\}", src, re.S):
        hdr = [re.sub(r"^.*\|", "", h).strip() for h in re.findall(r"^!(.*)$", table, re.M)]
        if page == "Boss" and "Collection log" not in hdr: continue  # quest-boss / mechanic tables have no drops
        if page == "Raids" and "Requirements" not in hdr: continue
        # On the Boss page "colspan=2 |Boss" spans the name and image cells, so data cells shift by one
        shift = 1 if page == "Boss" else 0
        col = {h: i + shift for i, h in enumerate(hdr)}; col["Boss"] = 0
        for row in re.split(r"\n\|-[^\n]*", table)[1:]:
            cells = [c for c in re.findall(r"^\|(?!\})(.*)$", row, re.M)]
            cells = [re.sub(r'^\s*(?:style|rowspan|colspan|class)="?[^|]*\|(?!\|)', "", c) for c in cells]
            if not cells: continue
            names = re.findall(r"\[\[([^|\]:]+)(?:\|[^\]]*)?\]\]", cells[0]) or re.findall(r"link=([^|\]]+)", cells[0])
            if not names: continue
            reqs = parse_requirements(cells[col["Requirements"]], qidx, problems, names[0]) if "Requirements" in col and col["Requirements"] < len(cells) else []
            drops = re.findall(r"\{\{plink\|([^|}]+)", cells[col["Collection log"]], re.I) if "Collection log" in col and col["Collection log"] < len(cells) else []
            if page == "Raids": drops = clog.get(names[0], [])
            for n in names:
                variant_reqs = [r for r in reqs if not r.get("qualifier") or r["qualifier"].lower() in n.lower()]
                bosses[n] = {"name": n, "requires": [dict((k, v) for k, v in r.items() if k != "qualifier") for r in variant_reqs],
                             "drops": [d.strip() for d in drops], "wiki": n.replace(" ", "_")}

    # cross-check Slayer levels with Infobox monster data
    for b in bosses.values():
        rows = wiki.bucket(f"bucket('infobox_monster').select('page_name','slayer_level').where('page_name','{b['name'].replace(chr(39), chr(92) + chr(39))}').limit(5).run()")
        lv = max([r.get("slayer_level") or 0 for r in rows] or [0])
        have = next((r["level"] for r in b["requires"] if r["type"] == "skill" and r["skill"] == "Slayer"), 0)
        if lv and have and lv != have: problems.append(f"{b['name']}: Boss page says Slayer {have or '-'}, infobox says {lv}")

    out = {"generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "source": dict(wiki.revision("Boss"), name="Old School RuneScape Wiki", url="https://oldschool.runescape.wiki/w/Boss",
                          licence="CC BY-NC-SA 3.0"),
           "bosses": bosses, "problems": problems}
    json.dump(out, open(os.path.join(ROOT, "data", "bosses.json"), "w"), indent=1, ensure_ascii=False)
    print(f"wrote data/bosses.json: {len(bosses)} bosses, {len(problems)} problems")
    for p in problems: print("  -", p)

if __name__ == "__main__":
    main()
