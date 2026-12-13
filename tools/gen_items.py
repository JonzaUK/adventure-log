#!/usr/bin/env python3
"""Generate data/items.json (item goals) and data/prices.json from the OSRS Wiki.

Items: every boss drop in data/bosses.json, plus every recipe output (Wiki Bucket
"recipe") made, up to three steps, from a boss drop. Each item lists where it drops
and how it is made, which the planner turns into a route.
Prices: prices.runescape.wiki /mapping and /latest, for every item referenced.
Rerun prices alone with --prices-only (they change by the minute; recipes don't).
"""
import json, os, sys, datetime
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wiki

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
now = lambda: datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

def load_recipes():
    rows = wiki.bucket_all(lambda l, o: f"bucket('recipe').select('page_name','production_json').limit({l}).offset({o}).run()")
    by_output = {}
    for r in rows:
        try: j = json.loads(r["production_json"])
        except (ValueError, TypeError): continue
        if not isinstance(j.get("output"), dict) or not j["output"].get("name"): continue
        skills = [{"skill": s["name"], "level": int(s["level"]), "boostable": s.get("boostable") == "Yes"}
                  for s in j.get("skills") or [] if str(s.get("level", "")).isdigit()]
        rec = {"materials": [{"item": m["name"], "qty": int(m["quantity"]) if str(m.get("quantity", "")).isdigit() else 1} for m in j.get("materials") or []],
               "skills": skills, "tools": j.get("tools") or None, "facility": j.get("facilities") or None, "page": r["page_name"]}
        by_output.setdefault(j["output"]["name"], []).append(rec)
    return by_output

def write_prices(names):
    mapping = wiki.prices("mapping")
    latest = wiki.prices("latest")["data"]
    by_name = {m["name"]: m for m in mapping}
    out = {}
    for n in sorted(names):
        m = by_name.get(n)
        if not m: continue
        p = latest.get(str(m["id"]), {})
        hi, lo = p.get("high"), p.get("low")
        out[n] = {"id": m["id"], "price": (hi + lo) // 2 if hi and lo else hi or lo, "high": hi, "low": lo,
                  "limit": m.get("limit"), "members": m.get("members")}
    json.dump({"generated": now(), "source": {"name": "OSRS Wiki real-time prices", "url": "https://prices.runescape.wiki/api/v1/osrs/latest",
               "note": "Mid price is the average of the latest instant-buy and instant-sell prices."}, "prices": out},
              open(os.path.join(ROOT, "data", "prices.json"), "w"), indent=0, ensure_ascii=False)
    print(f"wrote data/prices.json: {len(out)} of {len(names)} referenced items are on the GE")

def add_prices(extra):
    """Add items to data/prices.json (keeping everything already there), e.g. gear another generator found."""
    path = os.path.join(ROOT, "data", "prices.json")
    have = set(json.load(open(path))["prices"]) if os.path.exists(path) else set()
    if not set(extra) - have: return
    write_prices(have | set(extra))

def main():
    if "--prices-only" in sys.argv:
        items = json.load(open(os.path.join(ROOT, "data", "items.json")))["items"]
        path = os.path.join(ROOT, "data", "prices.json")
        names = set(items) | (set(json.load(open(path))["prices"]) if os.path.exists(path) else set())
        for it in items.values():
            for r in it["recipes"]: names |= {m["item"] for m in r["materials"]}
        return write_prices(names)
    bosses = json.load(open(os.path.join(ROOT, "data", "bosses.json")))["bosses"]
    recipes = load_recipes()
    drops = {}
    for b in bosses.values():
        for d in b["drops"]: drops.setdefault(d, []).append(b["name"])
    uses = {}  # material -> outputs
    for out, recs in recipes.items():
        for r in recs:
            for m in r["materials"]: uses.setdefault(m["item"], set()).add(out)
    items, frontier = {}, set(drops)
    for depth in range(4):
        nxt = set()
        for n in frontier:
            if n in items: continue
            items[n] = {"name": n, "drops": sorted(drops.get(n, [])), "recipes": recipes.get(n, [])}
            if depth < 3: nxt |= uses.get(n, set())
        frontier = nxt
    # materials that are themselves made from something (e.g. Ultor icon <- Ultor vestige) get their recipe too
    for n in list(items):
        for r in items[n]["recipes"]:
            for m in r["materials"]:
                if m["item"] not in items and m["item"] in recipes:
                    items[m["item"]] = {"name": m["item"], "drops": sorted(drops.get(m["item"], [])), "recipes": recipes[m["item"]], "materialOnly": True}
    json.dump({"generated": now(), "source": dict(wiki.revision("Bucket:Recipe"), name="Old School RuneScape Wiki (Bucket: recipe; Boss page drops)",
                                                    url="https://oldschool.runescape.wiki", licence="CC BY-NC-SA 3.0"), "items": items},
              open(os.path.join(ROOT, "data", "items.json"), "w"), indent=0, ensure_ascii=False)
    print(f"wrote data/items.json: {len(items)} items ({sum(1 for i in items.values() if i['recipes'])} with recipes)")
    names = set(items)
    for it in items.values():
        for r in it["recipes"]: names |= {m["item"] for m in r["materials"]}
    write_prices(names)

if __name__ == "__main__":
    main()
