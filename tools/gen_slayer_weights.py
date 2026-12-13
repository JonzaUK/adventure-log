#!/usr/bin/env python3
"""Add each Slayer master's task weights to data/slayer.json, from the masters' "/Slayer assignments"
pages on the OSRS Wiki: how likely each task is, and which tasks need an unlock bought with Slayer points."""
import json, os, re
import wiki
from gen_bosses import plain, strip

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PAGES = {"Turael": "Turael", "Spria": "Spria", "Mazchna": "Mazchna", "Vannaka": "Vannaka", "Chaeldar": "Chaeldar",
         "Konar": "Konar quo Maten", "Nieve": "Nieve", "Duradel": "Duradel", "Krystilia": "Krystilia"}

def rows(page):
    try:
        src = wiki.raw(page + "/Slayer assignments")
    except Exception:  # some masters keep the table on their own page
        src = wiki.raw(page)
    table = next((t for t in re.findall(r"\{\|.*?\n\|\}", src, re.S) if re.search(r"weight", t, re.I)), None)
    if not table:
        return None
    hdr = [plain(strip(h)).strip().lower() for h in re.findall(r"^!(?:[^|\n\[]*=[^|\n]*\|)?(.*)$", table, re.M)]
    hdr = [re.sub(r"[\[\]]", "", h) for h in hdr]
    out = []
    for row in re.split(r"\n\|-[^\n]*", table)[1:]:
        cells = re.findall(r"^\|(?!\})(.*)$", row, re.M)
        if len(cells) < 4:
            continue
        cells = [re.sub(r'^\s*data-sort-value="[^"]*"\s*\|', "", c) for c in cells]
        col = dict(zip(hdr, cells))
        col["weight"] = next((v for h, v in col.items() if "weight" in h), "")
        link = re.search(r"\[\[(?:Slayer task/)?([^|\]#]+)(?:#[^|\]]*)?(?:\|([^\]]+))?", col.get("monster", ""))
        w = re.search(r"\{\{\+=\|weight\|(\d+)", col.get("weight", "")) or re.search(r"^\s*(\d+)\s*$", col.get("weight", ""))
        if not link or not w:
            continue
        req = col.get("unlock requirement") or col.get("requirements") or ""
        unlock = re.search(r"''([^']+)''\s*(?:ability|unlock|extension)?[^,]*Slayer reward points", req)
        e = {"task": link.group(1).replace("_", " ").strip(), "label": plain(strip(link.group(2) or link.group(1))).strip(), "weight": int(w.group(1))}
        if unlock:
            e["unlock"] = unlock.group(1).strip()
        out.append(e)
    return out

def match(names, n):
    n = re.sub(r"\s*\(.*\)$", "", n.lower().strip())
    tries = [n, n + "s", n.rstrip("s"), n + "es", re.sub(r"y$", "ies", n), re.sub(r"f$", "ves", n), n.replace(" slayer task", "") + "s",
             re.sub(r"(\w+)$", lambda x: x.group(1) + "s", n)]
    if n.startswith("boss"):
        tries.append("bosses")
    for t in tries:
        if t in names:
            return names[t]
    return None

def main():
    path = os.path.join(ROOT, "data", "slayer.json")
    d = json.load(open(path))
    names = {k.lower(): k for k in d["tasks"]}
    masters, problems = {}, [p for p in d.get("problems", []) if not p.startswith("weights:")]
    for m, page in PAGES.items():
        rs = rows(page)
        if not rs:
            problems.append(f"weights: {m}: no assignments table"); continue
        tasks = {}
        for r in rs:
            key = match(names, r["task"]) or match(names, r["label"])
            if not key:  # kept, so the odds still add up; it just has no task data
                problems.append(f"weights: {m}: task {r['label']} not in slayer.json")
                key = r["label"]
            tasks[key] = {k: v for k, v in r.items() if k not in ("task", "label")}
        masters[m] = tasks
    d["weights"] = masters
    d["problems"] = problems
    json.dump(d, open(path, "w"), indent=0, ensure_ascii=False)
    print("weights:", {m: len(t) for m, t in masters.items()})
    for p in problems:
        if p.startswith("weights:"): print("  -", p)

if __name__ == "__main__":
    main()
