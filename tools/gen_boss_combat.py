#!/usr/bin/env python3
"""Add combat data to each boss in data/bosses.json, for the plugin's Boss tab: the monster's stats
(Infobox monster bucket) and the recommended gear from its /Strategies page (recommended_equipment bucket).
Same sources and format as the Slayer tasks in data/slayer.json."""
import json, os
import wiki
from gen_slayer import monsters, recommended

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

def main():
    path = os.path.join(ROOT, "data", "bosses.json")
    d = json.load(open(path))
    nomon, nogear = [], []
    for name, b in d["bosses"].items():
        page = b.get("wiki", name).replace("_", " ")
        mons = [m for m in monsters(page, "page_name") if m.get("hp")]
        b["monsters"] = mons
        styles = []
        for p in (page + "/Strategies", page):
            styles = recommended(p)
            if styles:
                break
        if not styles:
            # strategy kept on a parent page (Barrows, Dagannoth Kings, Inferno): follow the boss page's own /Strategies links
            links = wiki.api(action="query", prop="links", titles=page, pllimit=500, redirects=1)
            for pg in links["query"]["pages"].values():
                for l in pg.get("links", []):
                    if l["title"].endswith("/Strategies"):
                        styles = recommended(l["title"])
                        if styles:
                            b["strategyPage"] = l["title"]
                            break
                if styles:
                    break
        b["styles"] = styles
        if not mons: nomon.append(name)
        if not styles: nogear.append(name)
    d.setdefault("problems", [])
    d["problems"] = [p for p in d["problems"] if not p.startswith("combat:")]
    d["problems"] += [f"combat: {n}: no monster stats" for n in nomon] + [f"combat: {n}: no recommended gear" for n in nogear]
    json.dump(d, open(path, "w"), indent=0, ensure_ascii=False)
    print(f"bosses: {len(d['bosses'])}, without stats {len(nomon)}, without gear {len(nogear)}")
    print("  no stats:", nomon)
    print("  no gear:", nogear)

if __name__ == "__main__":
    main()
