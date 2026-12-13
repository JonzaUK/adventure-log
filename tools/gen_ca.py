#!/usr/bin/env python3
"""Combat Achievements from the OSRS Wiki into data/combat_achievements.json.

Tasks (id, name, tier, monster, type, task text) come from the Wiki's combat_achievement data table;
points per task and the points each tier's rewards need come from the "Combat Achievements" page.
The plugin reads which tasks are done, your points and the current thresholds from the client.
"""
import json, os, re, sys, time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wiki

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TIERS = ["Easy", "Medium", "Hard", "Elite", "Master", "Grandmaster"]


def tiers():
    text = wiki.raw("Combat Achievements")
    out = {}
    for t in TIERS:
        m = re.search(r"\|txt=" + t + r"\|[^\n]*\n\|[^\n]*\n\|(\d+)\n\|[^\n]*\n\|(\{\{Globals\|[^}]*\}\})", text)
        if not m:
            raise SystemExit("couldn't read points per task for " + t)
        req = wiki.api(action="expandtemplates", prop="wikitext", text=m.group(2))
        need = re.sub(r"[^\d]", "", req["expandtemplates"]["wikitext"])
        out[t] = {"points": int(m.group(1)), "required": int(need) if need else None}
    return out


def main():
    rows = wiki.bucket_all(lambda l, o: "bucket('combat_achievement').select('id','name','tier','monster','type','task')"
                                        f".limit({l}).offset({o}).run()")
    tasks = []
    for r in rows:
        if r.get("id") is None or r.get("tier") not in TIERS:
            continue
        tasks.append({"id": int(r["id"]), "name": r["name"], "tier": r["tier"], "monster": r.get("monster"),
                      "type": r.get("type"), "task": r.get("task")})
    tasks.sort(key=lambda t: t["id"])
    out = {"generated": time.strftime("%Y-%m-%d"),
           "source": {"name": "Old School RuneScape Wiki: Combat Achievements", "licence": "CC BY-NC-SA 3.0"},
           "tiers": tiers(), "tasks": tasks}
    json.dump(out, open(os.path.join(ROOT, "data", "combat_achievements.json"), "w"), indent=1, ensure_ascii=False)
    print(f"wrote data/combat_achievements.json: {len(tasks)} tasks; tiers {out['tiers']}")


if __name__ == "__main__":
    main()
