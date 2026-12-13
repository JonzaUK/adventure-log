#!/usr/bin/env python3
"""Combat bonuses of every item the Slayer gear tables recommend -> data/gear.json.

Source: the OSRS Wiki's Bucket:Infobox_bonuses. The plugin adds these up for each gear set it
suggests (yours / budget / best), so a set's strengths can be compared at a glance.
"""
import datetime, json, os, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wiki
from gen_bosses import quest_index

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FIELDS = {"stab_attack_bonus": "stab", "slash_attack_bonus": "slash", "crush_attack_bonus": "crush", "range_attack_bonus": "ranged",
          "magic_attack_bonus": "magic", "strength_bonus": "str", "ranged_strength_bonus": "rstr", "magic_damage_bonus": "mdmg",
          "prayer_bonus": "prayer", "weapon_attack_speed": "speed", "combat_style": "type"}

def q(s): return s.replace("\\", "\\\\").replace("'", "\\'")

# A reward line that gives the ability to wear something: "Ability to buy and wield the [[Dragon scimitar]]",
# "The ability to equip a [[green d'hide body]], [[rune platebody]], and [[dragon platebody]]". Not lines that
# only mention wearing in passing ("... while wearing [[Vyre noble clothing]]", "... which when equipped").
WEAR_LINE = re.compile(r"\b(?:abilit(?:y|ies)|able|can|allows?)\b([^.;\n]{0,50}?)\b(?:wield|equip|wear)\w*\b", re.I)
WEAR_NOT = re.compile(r"\b(?:while|when|without|which|not)\b", re.I)
SKILLS = {"attack", "strength", "defence", "ranged", "prayer", "magic", "runecraft", "construction", "hitpoints", "agility",
          "herblore", "thieving", "crafting", "fletching", "slayer", "hunter", "mining", "smithing", "fishing", "cooking",
          "firemaking", "woodcutting", "farming", "sailing"}


def wear_quests(qs, qidx, extra_names):
    """Items a quest must be done to wear, from each quest's rewards on the Wiki (its {{Quest rewards}} box)."""
    universe = {m["name"].lower(): m["name"] for m in wiki.prices("mapping")}
    for n in extra_names: universe.setdefault(n.lower(), n)
    items = json.load(open(os.path.join(ROOT, "data", "items.json")))
    for n in items.get("items", items): universe.setdefault(n.lower(), n)
    titles = [(k, v.get("gameName") or v["name"]) for k, v in qs.items() if not v.get("hidden") and v["kind"] != "diary"]
    found, groups = {}, {}

    def resolve(link):
        l = link.strip().lower()
        return universe.get(l) or (universe.get(l[:-1]) if l.endswith("s") else None)

    for i in range(0, len(titles), 50):
        batch = titles[i:i + 50]
        d = wiki.api(action="query", prop="revisions", rvprop="content", rvslots="main", redirects=1, titles="|".join(t for _, t in batch))
        back = {r["to"]: r["from"] for r in d["query"].get("redirects", [])}
        norm = {r["to"]: r["from"] for r in d["query"].get("normalized", [])}
        by_title = {t: k for k, t in batch}
        for page in d["query"]["pages"].values():
            if "revisions" not in page: continue
            t = back.get(page["title"], page["title"])
            key = by_title.get(norm.get(t, t))
            m = re.search(r"\|\s*rewards\s*=(.*?)(?:\n\|\s*\w+\s*=|\n\}\})", page["revisions"][0]["slots"]["main"]["*"], re.S)
            if not key or not m: continue
            for line in m.group(1).split("\n"):
                line = re.sub(r"\([^()]*\)", "", line)  # "(with level 60 [[Attack]])"
                w = WEAR_LINE.search(line)
                if not w or WEAR_NOT.search(w.group(1)): continue
                links = [l for l in re.findall(r"\[\[([^\]|#]+)", line[w.end():]) if l.strip().lower() not in SKILLS]
                if not links:  # "An [[elemental shield]], as well as the ability to make and wield them"
                    links = [l for l in re.findall(r"\[\[([^\]|#]+)", line[:w.start()]) if l.strip().lower() not in SKILLS]
                for l in links:
                    n = resolve(l)
                    if n: found.setdefault(n, [])
                    if n and key not in found[n]: found[n].append(key)
                    if not n: groups.setdefault(l.strip(), []).append(key)
    # A link to a group of items ("[[ancient rings]]"): the items in that page's Grand Exchange table
    for g, keys in groups.items():
        try:
            text = wiki.raw(g[0].upper() + g[1:])
        except Exception:
            continue
        for n in re.findall(r"\{\{CostLine\|([^|}]+)", text):
            n = resolve(n)
            if not n: continue
            found.setdefault(n, [])
            for k in keys:
                if k not in found[n]: found[n].append(k)
    return found


def main():
    slayer = json.load(open(os.path.join(ROOT, "data", "slayer.json")))
    names = set()
    bosses = json.load(open(os.path.join(ROOT, "data", "bosses.json")))["bosses"]
    for t in list(slayer["tasks"].values()) + list(bosses.values()):
        for st in t.get("styles", []):
            for picks in st["slots"].values():
                for p in picks:
                    for n in [p["item"]] + p.get("or", []):
                        names.add(n.split("#")[0].strip())
    names = sorted(n for n in names if n)
    out, sel = {}, ",".join(f"'{f}'" for f in ["page_name", "equipment_slot"] + list(FIELDS))
    for i in range(0, len(names), 40):
        batch = names[i:i + 40]
        cond = ",".join(f"{{'page_name','{q(n)}'}}" for n in batch)
        for r in wiki.bucket(f"bucket('infobox_bonuses').select({sel}).where(bucket.Or({cond})).limit(500).run()"):
            n = r["page_name"]
            if n in out: continue  # first version of a multi-version item
            e = {"slot": r.get("equipment_slot")}
            for f, k in FIELDS.items():
                v = r.get(f)
                if v not in (None, 0, ""): e[k] = v
            out[n] = e
    missing = [n for n in names if n not in out]

    # Quests an item needs before you can get or use it. The Wiki has no field for this; its item pages
    # say it in the opening paragraph ("... after completing the entire [[Recipe for Disaster]] quest").
    # Only quest links within a few words after a completion phrase count.
    qs = json.load(open(os.path.join(ROOT, "data", "quests.json")))["quests"]
    qidx = quest_index(qs)
    known = {m["name"].lower() for m in wiki.prices("mapping")} | {n.lower() for n in names}  # item names
    for k, v in qs.items():  # a quest split into parts (Recipe for Disaster) is done when its last part is
        g = v.get("gameName") or ""
        if " - " in g and k.endswith("_FINALE"): qidx.setdefault(g.split(" - ")[0].lower(), k)
    # the sentence must be about getting or using the item, and not say it isn't needed
    about = re.compile(r"\b(wield|wear|worn|equip|purchas|bought|buy|obtain|creat|made|make|unlock|receiv|reward|access)", re.I)
    other = re.compile(r"\b(not|no longer|recharg|charge|teleport|toggle|discount|cheaper|only req|reduc)", re.I)
    phrase = re.compile(r"(?:after|upon|requires?|requiring|following)\s+(?:the\s+)?(?:completion of|completing|having completed)\s+"
                        r"(?:(?:the|entire|full|partial|both|either)\s+)*\[\[([^\]|#]+)", re.I)
    for i in range(0, len(names), 50):
        batch = [n for n in names[i:i + 50] if n in out]
        if not batch: continue
        d = wiki.api(action="query", prop="revisions", rvprop="content", rvslots="main", redirects=1, titles="|".join(batch))
        back = {r["to"]: r["from"] for r in d["query"].get("redirects", [])}
        for page in d["query"]["pages"].values():
            if "revisions" not in page: continue
            text = page["revisions"][0]["slots"]["main"]["*"]
            name = back.get(page["title"], page["title"])
            lead = re.sub(r"\{\{(?:[^{}]|\{\{[^{}]*\}\})*\}\}", "", text.split("\n==")[0])  # opening paragraphs, templates removed
            found = []
            lead = re.sub(r"\([^()]*\)", "", lead)  # asides, e.g. "(or less after the Elite diary)"
            for sentence in re.split(r"(?<=[.!?])\s+", lead):
                if not about.search(sentence) or other.search(sentence): continue
                for m in phrase.finditer(sentence):
                    if re.search(r"\]\]s?\s+(?:obtained|received|bought|purchased|unlocked|given|made)\s*$", sentence[:m.start()], re.I):
                        continue  # about another linked item ("[[Ava's device]]s obtained upon completion of ...")
                    later = [l for l in re.findall(r"\[\[([^\]|#]+)", sentence[m.end():]) if l.strip().lower() in known]
                    if any(l.strip().lower() not in (name.lower(), name.lower() + "s") for l in later):
                        continue  # about another item ("Upon completion of [[X]], players can equip the [[mind shield]]")
                    k = qidx.get(m.group(1).strip().lower())
                    if k and k not in found: found.append(k)
            if found and name in out: out[name]["quests"] = found

    wear = wear_quests(qs, qidx, names)
    for n, e in out.items():  # the item-page sentences above count too
        for k in e.get("quests", []):
            wear.setdefault(n, [])
            if k not in wear[n]: wear[n].append(k)

    # Elemental combat spells (standard spellbook), for monsters with an elemental weakness
    spells = []
    for r in wiki.bucket("bucket('infobox_spell').select('page_name','spellbook','json').limit(1000).run()"):
        j = json.loads(r["json"])
        m = re.fullmatch(r"(Wind|Water|Earth|Fire) (Strike|Bolt|Blast|Wave|Surge)", r["page_name"])
        if m and j.get("type") == "Combat" and str(j.get("level", "")).isdigit():
            dmg = re.search(r"\|\s*damage\s*=\s*(\d+)", wiki.raw(r["page_name"]))
            spells.append({"name": r["page_name"], "element": m.group(1).replace("Wind", "Air"), "level": int(j["level"]),
                           "damage": int(dmg.group(1)) if dmg else None})
    spells.sort(key=lambda x: x["level"])

    # Item ids, so the plugin can read each item's wear requirements from the game's own item data
    for i in range(0, len(names), 40):
        batch = [n for n in names[i:i + 40] if n in out]
        if not batch: continue
        cond = ",".join(f"{{'item_name','{q(n)}'}}" for n in batch)
        for r in wiki.bucket(f"bucket('infobox_item').select('item_name','item_id').where(bucket.Or({cond})).limit(500).run()"):
            ids = r.get("item_id")
            ids = ids if isinstance(ids, list) else [ids]
            ids = [int(x) for x in ids if str(x).strip().isdigit()]
            e = out.get(r["item_name"])
            if e is not None and ids and "id" not in e: e["id"] = ids[0]
    data = {"generated": datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"),
            "source": {"name": "Old School RuneScape Wiki: Bucket:Infobox_bonuses", "url": "https://oldschool.runescape.wiki/w/Bucket:Infobox_bonuses",
                       "licence": "CC BY-NC-SA 3.0"},
            "items": out, "missing": missing, "spells": spells, "wearQuests": dict(sorted(wear.items()))}
    json.dump(data, open(os.path.join(ROOT, "data", "gear.json"), "w"), indent=0, ensure_ascii=False)
    # prices (and item ids) for the quest-locked items too, so they can be planned as goals and bought
    from gen_items import add_prices
    add_prices(set(wear) | set(out))
    print(f"wrote data/gear.json: {len(out)} of {len(names)} recommended items ({len(missing)} without a bonuses table), {len(spells)} elemental spells, {sum(1 for e in out.values() if 'id' in e)} item ids, {sum(1 for e in out.values() if 'quests' in e)} with quest requirements, {len(wear)} items that need a quest to wear")

if __name__ == "__main__":
    main()
