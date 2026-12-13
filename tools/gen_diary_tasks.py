#!/usr/bin/env python3
"""Write data/diary_tasks.json: every achievement diary task and what it needs, from the task tables on the
OSRS Wiki's diary pages ("Ardougne Diary" and so on). Keys match the diaries in data/quests.json (ARDOUGNE_EASY)."""
import datetime, json, os, re
import wiki
from gen_bosses import quest_index, parse_requirements, plain, strip

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PAGES = ["Ardougne Diary", "Desert Diary", "Falador Diary", "Fremennik Diary", "Kandarin Diary", "Karamja Diary",
         "Kourend & Kebos Diary", "Lumbridge & Draynor Diary", "Morytania Diary", "Varrock Diary", "Western Provinces Diary",
         "Wilderness Diary"]

def tidy(reqs, qidx):
    """Keep what the plugin can check against your account (skills, quests, quest points, combat): items and
    "how" notes are Quest Helper's job. "Completion of [[Quest]]" lines become quest requirements."""
    out = []
    for r in reqs:
        if r["type"] == "other":
            m = re.match(r"^(?:\{\{[^}]*\}\}\s*)?(?:Completion of|Completed)\s+(?:the\s+)?(.+?)\.?$", r["text"].strip(), re.I)
            k = m and qidx.get(m.group(1).strip().lower())
            if k:
                out.append({"type": "quest", "quest": k})
            continue
        if r["type"] in ("any", "all"):
            sub = tidy(r["of"], qidx)
            if r["type"] == "any" and len(sub) < len(r["of"]):
                continue  # an "or" with an unchecked branch can't be judged
            if sub:
                out.append(dict(r, of=sub) if len(sub) > 1 else sub[0])
            continue
        out.append(r)
    return out

def main():
    quests = json.load(open(os.path.join(ROOT, "data", "quests.json")))["quests"]
    qidx = quest_index(quests)
    diaries, problems = {}, []
    for page in PAGES:
        src = wiki.raw(page)
        prefix = page.split()[0].upper()
        for m in re.finditer(r'\{\|[^\n]*data-diary-tier="(\w+)"[^\n]*\n(.*?)\n\|\}', src, re.S):
            key = f"{prefix}_{m.group(1).upper()}"
            if key not in quests:
                problems.append(f"{page}: {key} not in quests.json"); continue
            tasks = []
            for row in re.split(r"\n\|-[^\n]*", m.group(2))[1:]:
                cells = re.split(r"\n\|(?!\})", "\n" + row.strip())[1:]
                if len(cells) < 2: continue
                text = re.sub(r"^\d+\.\s*", "", plain(strip(cells[0].split("\n")[0]))).strip()
                cell = re.sub(r"\n\*+", "<br>", "\n" + cells[1].strip()).strip()
                cell = re.sub(r"^(<br>)+", "", cell)
                reqs = [] if re.search(r"\{\{NA|^\s*none\s*$", cell, re.I) else parse_requirements(cell, qidx, problems, f"{key}: {text[:40]}")
                text = re.sub(r"\{\{[^}]*\}\}", "", text).strip()
                tasks.append({"task": text, "requires": tidy(reqs, qidx)})
            diaries[key] = tasks
    out = {"generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "source": {"name": "Old School RuneScape Wiki: achievement diary pages", "url": "https://oldschool.runescape.wiki/w/Achievement_Diary",
                      "licence": "CC BY-NC-SA 3.0"},
           "diaries": diaries, "problems": problems}
    json.dump(out, open(os.path.join(ROOT, "data", "diary_tasks.json"), "w"), indent=0, ensure_ascii=False)
    print(f"wrote data/diary_tasks.json: {len(diaries)} diaries, {sum(len(t) for t in diaries.values())} tasks, {len(problems)} problems")
    for p in problems[:25]: print("  -", p)

if __name__ == "__main__":
    main()
