#!/usr/bin/env python3
"""Generate data/slayer.json from the OSRS Wiki's "Slayer task/..." pages.

Per task: requirements (Infobox Slayer), which masters assign it, the monsters in it
(Bucket infobox_monster, by slayer_category) with their defences and weaknesses, the
locations table (place, map pins, spawns, multicombat, cannon, safespot, notes), and the
Wiki's recommended equipment per combat style, each slot ranked best first
(Bucket recommended_equipment). Location access is added by gen_access.py.
Requires data/quests.json.
"""
import json, os, re, sys, datetime
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wiki
from gen_bosses import quest_index, parse_requirements, plain, strip

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MASTERS = ["turael", "spria", "mazchna", "vannaka", "chaeldar", "konar", "nieve", "duradel", "krystilia", "mortimer"]
SLOTS = ["head", "cape", "neck", "ammo", "weapon", "body", "shield", "legs", "hands", "feet", "ring", "special"]
q = lambda s: s.replace("'", "\\'")

def infobox(src, name):
    m = re.search(r"\{\{" + name + r"\s*\n(.*?)\n\}\}", src, re.S | re.I)
    out = {}
    if not m: return out
    for line in re.split(r"\n\|", "\n" + m.group(1)):
        if "=" in line:
            k, v = line.split("=", 1); out[k.strip().lstrip("|").lower()] = v.strip()
    return out

def item_name(cell):
    """A ranked equipment entry -> (item, note). Entries are plinks, sometimes with '(or: ...)' or notes."""
    names = [n for n in re.findall(r"\[\[(?!File:)([^|\]]+)(?:\|[^\]]*)?\]\]", cell)]
    if names and "#" in names[0]:  # a link to a section ("God capes#Imbuing"): use the pictured item
        pic = re.search(r"\[\[File:([^|\]]+?)\.png", cell)
        names[0] = pic.group(1) if pic else names[0].split("#")[0]
    names = names or [plain(cell)]
    note = plain(UNIQ.sub("", re.sub(r"<span.*?</span>", "", cell))).replace(names[0], "").strip(" ()/") or None
    return names[0].strip(), [n.strip() for n in names[1:]], note

UNIQ = re.compile(r"\x7f'\"`UNIQ--[^`]*-QINU`\"'\x7f\s*>?\s*")

def place_name(s):
    """Location cell -> plain name: footnote templates dropped, floor and fairy ring templates spelled out."""
    s = strip(s)
    s = re.sub(r"\{\{(?:Refn|NamedRef|efn)\|(?:[^{}]|\{\{[^{}]*\}\})*\}\}", "", s, flags=re.I)
    s = re.sub(r"\{\{FloorNumber\|(?:uk=)?(\d+)[^}]*\}\}", r"floor \1", s, flags=re.I)
    s = re.sub(r"\{\{Fairycode\|([A-Za-z]{3})[^}]*\}\}", lambda m: "fairy ring " + m.group(1).upper(), s, flags=re.I)
    open_at = []  # cut at a template the cell split left unclosed
    for m in re.finditer(r"\{\{|\}\}", s):
        if m.group() == "{{": open_at.append(m.start())
        elif open_at: open_at.pop()
    if open_at: s = s[:open_at[0]]
    return plain(s)

def flag(cell):
    c = cell.lower()
    return True if "{{yes" in c else False if "{{no" in c else None

def locations(src, qidx, problems, task):
    m = re.search(r"===\s*Locations\s*===(.*?)(?:\n==[^=]|\Z)", src, re.S)
    if not m: return []
    out = []
    for table in re.findall(r"\{\|.*?\n\|\}", m.group(1), re.S):
        hdr = [re.sub(r"^.*\|", "", h).strip().lower() for h in re.findall(r"^!(.*)$", table, re.M)]
        if "location" not in hdr: continue
        for row in re.split(r"\n\|-[^\n]*", table)[1:]:
            # cells start with "|" at line start, but the Map template spans lines: split on top-level cells only
            cells, cur, depth = [], None, 0
            for line in row.split("\n"):
                if depth == 0 and line.startswith("|") and not line.startswith("|}"):
                    if cur is not None: cells.append(cur)
                    cur = line[1:]
                elif cur is not None: cur += "\n" + line
                depth += line.count("{{") - line.count("}}")
            if cur is not None: cells.append(cur)
            if len(cells) < len(hdr): continue
            c = dict(zip(hdr, cells))
            pins = [(int(x), int(y)) for x, y in re.findall(r"\|(\d{3,5}),(\d{3,5})", c.get("maplink", ""))]
            plane = re.search(r"\|\s*plane\s*=\s*(\d)", c.get("maplink", ""))
            notes = strip(c.get("notes", ""))
            loc = {"name": place_name(c["location"]), "pins": pins[:40], "plane": int(plane.group(1)) if plane else 0,
                   "amount": int(re.sub(r"\D", "", c.get("amount", "")) or 0) or None,
                   "multi": flag(c.get("multicombat", "")), "cannon": flag(c.get("cannonable", "")),
                   "safespot": flag(c.get("safespottable", "")), "notes": plain(notes) or None}
            if re.search(r"task only|on task", notes, re.I): loc["taskOnly"] = True
            w = re.search(r"Level (\d+)(?:-(\d+))? \[\[Wilderness", notes)
            if w or "wilderness" in loc["name"].lower(): loc["wilderness"] = int(w.group(1)) if w else True
            out.append(loc)
    return out

def loclines(page):
    """{{LocLine}} entries on a monster page -> [{name, pins, plane, levels, members}]."""
    try: src = wiki.raw(page)
    except Exception: return []
    out = []
    for m in re.finditer(r"\{\{LocLine(.*?)\n\}\}", src, re.S | re.I):
        body = m.group(1)
        f = dict((k.strip().lower(), v.strip()) for k, v in re.findall(r"\|\s*([a-zA-Z]+)\s*=\s*((?:\[\[[^\]]*\]\]|\{\{[^}]*\}\}|[^|\n])*)", body))
        if not f.get("location"): continue
        pins = [(int(x), int(y)) for x, y in re.findall(r"x:(\d+),y:(\d+)", body)]
        out.append({"name": place_name(f["location"]), "pins": pins, "plane": int(f.get("plane") or 0),
                    "levels": f.get("levels"), "members": f.get("members", "").lower().startswith("y")})
    return out

def recommended(page):
    rows = wiki.bucket(f"bucket('recommended_equipment').select('page_name','json').where('page_name','{q(page)}').limit(20).run()")
    styles = []
    for r in rows:
        j = json.loads(r["json"])
        slots = {}
        for slot, items in (j.get("Recommended Equipment") or {}).items():
            ranked = []
            for cell in items:
                name, alts, note = item_name(cell)
                e = {"item": name}
                if alts: e["or"] = alts
                if note: e["note"] = note
                ranked.append(e)
            slots[slot] = ranked
        styles.append({"style": j.get("style") or "Other", "slots": {s: slots[s] for s in SLOTS if s in slots}})
    return styles

def monsters(task, field="slayer_category"):
    rows = wiki.bucket(f"bucket('infobox_monster').select('page_name','name','combat_level','hitpoints','attribute','attack_style','max_hit',"
                       f"'stab_defence_bonus','slash_defence_bonus','crush_defence_bonus','magic_defence_bonus','range_defence_bonus',"
                       f"'light_range_defence_bonus','standard_range_defence_bonus','heavy_range_defence_bonus','defence_level','magic_level',"
                       f"'elemental_weakness','elemental_weakness_percent','cannon_immune','thrall_immune','poison_resistance','venom_resistance',"
                       f"'slayer_level','size','is_aggressive','default_version','version_anchor','id').where('{field}','{q(task)}').limit(200).run()")
    out, seen = [], set()
    for r in rows:
        key = (r.get("page_name"), r.get("combat_level"), r.get("hitpoints"))
        if key in seen: continue
        seen.add(key)
        m = {"name": r.get("name") or r["page_name"], "page": r["page_name"], "combat": r.get("combat_level"), "hp": r.get("hitpoints"),
             "defence": {k: r.get(f"{k}_defence_bonus") for k in ("stab", "slash", "crush", "magic", "range", "light_range", "standard_range", "heavy_range")},
             "defenceLevel": r.get("defence_level"), "magicLevel": r.get("magic_level"),
             "attributes": r.get("attribute") or [], "attackStyle": r.get("attack_style"), "maxHit": r.get("max_hit"),
             "weakness": r.get("elemental_weakness"), "weaknessPct": r.get("elemental_weakness_percent"),
             "cannonImmune": r.get("cannon_immune"), "size": r.get("size"), "aggressive": r.get("is_aggressive")}
        if r.get("version_anchor"): m["version"] = r["version_anchor"]
        ids = r.get("id") if isinstance(r.get("id"), list) else [r.get("id")]
        ids = [int(x) for x in ids if str(x).strip().isdigit()]
        if ids: m["npcId"] = ids[0]  # for opening the Wiki DPS calculator on this monster
        out.append(m)
    return sorted(out, key=lambda m: (m["combat"] is None, m["combat"] or 0))

def main():
    quests = json.load(open(os.path.join(ROOT, "data", "quests.json")))["quests"]
    qidx = quest_index(quests)
    d = wiki.api(action="query", list="allpages", apprefix="Slayer task/", apnamespace=0, aplimit=500, apfilterredir="nonredirects")
    pages = [p["title"] for p in d["query"]["allpages"]]
    tasks, problems = {}, []
    for page in pages:
        name = page.split("/", 1)[1]
        src = wiki.raw(page)
        ib = infobox(src, "Infobox Slayer")
        reqs = []
        for k in ("skillreq", "combatreq"):
            if ib.get(k) and "{{NA" not in ib[k]: reqs += parse_requirements(ib[k], qidx, problems, name)
        if ib.get("otherreq") and "{{NA" not in ib["otherreq"] and ib["otherreq"].lower() not in ("none", "n/a"):
            # "[[Priest in Peril]] or [[Fairytale II]]": quest links become quest requirements
            other = strip(re.sub(r"\{\{Cite[^{}]*(?:\{\{[^{}]*\}\}[^{}]*)*\}\}", "", ib["otherreq"]))
            alts = [qidx.get(x.lower()) for x in re.findall(r"\[\[([^|\]]+)", other)]
            if alts and all(alts) and re.search(r"\bor\b", other):
                reqs.append({"type": "any", "of": [{"type": "quest", "quest": a} for a in alts], "text": plain(other)})
            elif alts and all(alts):
                reqs += [{"type": "quest", "quest": a} for a in alts]
            elif plain(other).strip().strip(".").lower() not in ("none", "n/a", ""):
                reqs.append({"type": "other", "text": plain(other)})
        reqs = [r for r in reqs if not (r["type"] == "other" and plain(r["text"]).strip().strip(".").lower() in ("none", "n/a", ""))]
        for r in reqs:
            if r["type"] == "combat": r["soft"] = True
        masters = {}
        for mname in MASTERS:
            v = ib.get(mname, "")
            if v and "{{NA" not in v and re.search(r"\d", v):
                w = re.search(r"Weighting (\d+)", v)
                masters[mname.title()] = {"amount": plain(re.sub(r"\(Weighting \d+\)", "", v)).strip(), "weight": int(w.group(1)) if w else None}
        mons = monsters(name)
        locs = locations(src, qidx, problems, name)
        if not locs:  # most task pages have no table: gather the monsters' own location lines
            merged = {}
            for mp in dict.fromkeys(m["page"] for m in mons if m["combat"]):
                for l in loclines(mp):
                    e = merged.setdefault((l["name"], l["plane"]), {"name": l["name"], "pins": [], "plane": l["plane"], "monsters": []})
                    e["pins"] += l["pins"]; e["monsters"].append(mp + (f" ({l['levels']})" if l.get("levels") else ""))
                    if "wilderness" in l["name"].lower(): e["wilderness"] = True
            for e in merged.values(): e["amount"] = len(e["pins"]) or None; e["pins"] = e["pins"][:40]
            locs = sorted(merged.values(), key=lambda e: -(e["amount"] or 0))
        styles = recommended(page)
        if not styles:  # fall back to the monsters' strategy pages
            for mp in dict.fromkeys([name.rstrip("s")] + [m["page"] for m in mons]):
                styles = recommended(mp + "/Strategies")
                if styles: break
        tasks[name] = {"name": name, "page": page, "requires": reqs, "masters": masters,
                       "monsters": mons, "locations": locs, "styles": styles}
        if not tasks[name]["monsters"]: problems.append(f"{name}: no monsters with this slayer category")
        if not tasks[name]["locations"]: problems.append(f"{name}: no locations table")
        if not tasks[name]["styles"]: problems.append(f"{name}: no recommended equipment")
    out = {"generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "source": {"name": "Old School RuneScape Wiki: Slayer task pages, Buckets infobox_monster and recommended_equipment",
                      "url": "https://oldschool.runescape.wiki/w/Slayer_task", "licence": "CC BY-NC-SA 3.0"},
           "tasks": tasks, "problems": problems}
    json.dump(out, open(os.path.join(ROOT, "data", "slayer.json"), "w"), indent=0, ensure_ascii=False)
    print(f"wrote data/slayer.json: {len(tasks)} tasks, {sum(len(t['locations']) for t in tasks.values())} locations, {len(problems)} problems")
    for p in problems: print("  -", p)

if __name__ == "__main__":
    main()
