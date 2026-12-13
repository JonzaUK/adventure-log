#!/usr/bin/env python3
"""Cross-check data/quests.json (from Quest Helper) against the OSRS Wiki's own quest
requirements (Bucket "quest", field "requirements") and write data/crosscheck.md.

Compares, per quest: direct prerequisite quests, skill levels, quest points.
A difference isn't automatically an error in either source (the Wiki sometimes lists
requirements of prerequisites, Quest Helper sometimes lists optional ones), so this
is a review list, not an automatic fix. The one exception: with --apply, prerequisite
quests that only the Wiki lists are added to data/quests.json (marked "from": "wiki"),
because a missing prerequisite breaks a route while an extra one only lengthens it.
"""
import json, os, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wiki
from gen_bosses import quest_index

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

def wiki_reqs(text, qidx):
    skills, qp, quests, unknown = {}, None, set(), set()
    for m in re.finditer(r'data-skill="([^"]+)" data-level="(\d+)"', text):
        if m.group(1) == "Quest points": qp = int(m.group(2))
        elif m.group(1) not in ("Combat level", "Combat"): skills[m.group(1)] = max(skills.get(m.group(1), 0), int(m.group(2)))
    # quest tree: bullet lines that are just a quest link; direct prerequisites are the shallowest level
    rows = []
    for line in text.split("\n"):
        m = re.match(r"^(\*+)\s*(?:''')?\[\[([^|\]#]+)(?:\|[^\]]*)?\]\](?:''')?\s*(?:\(.*\))?\s*$", line.strip())
        if m:
            k = qidx.get(m.group(2).strip().lower())
            if k: rows.append((len(m.group(1)), k))
            elif "quest" in text.lower(): unknown.add(m.group(2))
    if rows:
        top = min(d for d, _ in rows)
        quests = {k for d, k in rows if d == top}
    return skills, qp, quests

def main():
    data = json.load(open(os.path.join(ROOT, "data", "quests.json")))
    Q = data["quests"]
    qidx = quest_index(Q)
    rows = wiki.bucket_all(lambda l, o: f"bucket('quest').select('page_name','requirements').limit({l}).offset({o}).run()")
    by_key = {}
    for r in rows:
        k = qidx.get(r["page_name"].lower())
        if k: by_key[k] = r
    lines, n_same, n_diff, missing = [], 0, 0, []
    for k, q in sorted(Q.items(), key=lambda kv: kv[1]["name"]):
        if q.get("hidden") or q["kind"] == "diary": continue
        r = by_key.get(k)
        if not r: missing.append(q["name"]); continue
        ws, wqp, wq = wiki_reqs(r.get("requirements") or "", qidx)
        gs = {x["skill"]: x["level"] for x in q["requires"] if x["type"] == "skill"}
        gq = {x["quest"] for x in q["requires"] if x["type"] == "quest" and x.get("from") != "wiki"}
        gqp = next((x["amount"] for x in q["requires"] if x["type"] == "qp"), None)
        d = []
        for s in sorted(set(ws) | set(gs)):
            if ws.get(s) != gs.get(s): d.append(f"{s}: Wiki {ws.get(s, '–')}, Quest Helper {gs.get(s, '–')}")
        for x in sorted(wq - gq):
            d.append(f"prerequisite only on Wiki: {Q[x]['name']}" + (" (added)" if "--apply" in sys.argv else ""))
            if "--apply" in sys.argv: q["requires"].append({"type": "quest", "quest": x, "from": "wiki"})
        for x in sorted(gq - wq): d.append(f"prerequisite only in Quest Helper: {Q[x]['name']}")
        if (wqp or None) != gqp: d.append(f"quest points: Wiki {wqp or '–'}, Quest Helper {gqp or '–'}")
        if d: n_diff += 1; lines.append(f"### {q['name']}\n" + "\n".join("- " + x for x in d))
        else: n_same += 1
    head = (f"# Quest Helper vs OSRS Wiki requirements\n\nGenerated from quest-helper@{data['source']['commit'][:10]} and the Wiki's quest Bucket.\n\n"
            f"- {n_same} quests agree exactly\n- {n_diff} quests differ (below)\n- {len(missing)} not found on the Wiki under the same name: {', '.join(missing) or 'none'}\n\n")
    open(os.path.join(ROOT, "data", "crosscheck.md"), "w").write(head + "\n\n".join(lines) + "\n")
    if "--apply" in sys.argv:
        data["wikiCrosscheck"] = {"addedEdgesFrom": "OSRS Wiki Bucket:quest", "at": wiki.revision("Bucket:Quest")["timestamp"]}
        json.dump(data, open(os.path.join(ROOT, "data", "quests.json"), "w"), indent=1, ensure_ascii=False)
    print(head)

if __name__ == "__main__":
    main()
