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
          "prayer_bonus": "prayer", "weapon_attack_speed": "speed"}

def q(s): return s.replace("\\", "\\\\").replace("'", "\\'")

def main():
    slayer = json.load(open(os.path.join(ROOT, "data", "slayer.json")))
    names = set()
    for t in slayer["tasks"].values():
        for st in t["styles"]:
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
            lead = re.sub(r"\{\{(?:[^{}]|\{\{[^{}]*\}\})*\}\}", "", text.split("\n==")[0])  # opening paragraphs, templates removed
            found = []
            lead = re.sub(r"\([^()]*\)", "", lead)  # asides, e.g. "(or less after the Elite diary)"
            for sentence in re.split(r"(?<=[.!?])\s+", lead):
                if not about.search(sentence) or other.search(sentence): continue
                for m in phrase.finditer(sentence):
                    if re.search(r"\]\]s?\s+(?:obtained|received|bought|purchased|unlocked|given|made)\s*$", sentence[:m.start()], re.I):
                        continue  # about another linked item ("[[Ava's device]]s obtained upon completion of ...")
                    k = qidx.get(m.group(1).strip().lower())
                    if k and k not in found: found.append(k)
            name = back.get(page["title"], page["title"])
            if found and name in out: out[name]["quests"] = found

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
            "items": out, "missing": missing, "spells": spells}
    json.dump(data, open(os.path.join(ROOT, "data", "gear.json"), "w"), indent=0, ensure_ascii=False)
    print(f"wrote data/gear.json: {len(out)} of {len(names)} recommended items ({len(missing)} without a bonuses table), {len(spells)} elemental spells, {sum(1 for e in out.values() if 'id' in e)} item ids, {sum(1 for e in out.values() if 'quests' in e)} with quest requirements")

if __name__ == "__main__":
    main()
