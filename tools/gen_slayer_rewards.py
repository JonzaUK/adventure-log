#!/usr/bin/env python3
"""Write data/slayer_rewards.json: Slayer reward shop unlocks, extensions and items with their point costs
(OSRS Wiki "Slayer Rewards"), and the points each master gives per task (Wiki "Slayer reward point").

So the plugin can tell which rewards you already have, each unlock and extension is matched to RuneLite's
game variable for it (gameval VarbitID, BSD 2-Clause) by the monster it is about: "Need more darkness" is
about [[Dark beast]]s, and the variable is SLAYER_LONGER_DARKBEASTS. Rewards with no clear match have no
variable, and the plugin shows them without a done/not-done mark."""
import datetime, json, os, re, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wiki, gamevals

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LINK = re.compile(r"\[\[([^\]|#]+)(?:#[^\]|]*)?(?:\|[^\]]*)?\]\]")


def plain(s):
    s = re.sub(r"<ref[^>]*/>|<ref[^>]*>.*?</ref>", "", s, flags=re.S)
    s = re.sub(r"\{\{[^{}]*\}\}", "", s)
    s = LINK.sub(lambda m: m.group(0)[2:-2].split("|")[-1], s)
    s = re.sub(r"'''?|<[^>]+>", "", s)
    return re.sub(r"\s+", " ", s).strip()


def section(text, name):
    m = re.search(r"\n===\s*%s\s*===(.*?)(?=\n==)" % name, text, re.S)
    return m.group(1) if m else ""


def rows(table):
    for row in table.split("\n|-")[1:]:
        body = row.split("\n|}")[0]
        cells = [c.strip() for c in re.split(r"\n\|(?!-|\})|\|\|", "\n" + body.split("\n", 1)[-1] if body.startswith(" id=") else "\n" + body)[1:]]
        yield [c for c in cells]


def norm(s):
    return re.sub(r"[^a-z]", "", s.lower())


def match_var(names, links, kind, notes=""):
    """The varbit for an unlock or extension, by the monster its notes link to. An unlock only matches a
    task-unlock variable when its notes say masters will assign the monster, and a finishing-blow variable
    when they talk about the finishing blow."""
    if kind == "Extend":
        prefixes = ("SLAYER_LONGER_",)
    elif re.search(r"\bassign\b", notes, re.I):
        prefixes = ("SLAYER_UNLOCK_",)
    elif re.search(r"finishing blow", notes, re.I):
        prefixes = ("SLAYER_AUTOKILL_",)
    else:
        return None
    for l in links:
        n = norm(l)
        for cand in (n, n + "s", n + "es", n[:-1] + "ies" if n.endswith("y") else n):
            for p in prefixes:
                for v in names:
                    if v.startswith(p) and norm(v[len(p):]) == cand:
                        return v
    return None


def main():
    text = wiki.raw("Slayer Rewards")
    varbits = gamevals.table("VarbitID")
    out = []
    for kind in ("Unlock", "Extend", "Buy"):
        for cells in rows(section(text, kind)):
            cells = [c for c in cells if not c.startswith("[[File:") and c != ""]
            if len(cells) < 2:
                continue
            name = plain(cells[0])
            cost = re.sub(r"[^\d]", "", plain(cells[1]).split("(")[0])
            if not name or not cost:
                continue
            notes = cells[-1] if len(cells) > 2 else ""
            r = {"name": name, "kind": kind.lower(), "cost": int(cost), "notes": plain(notes)[:300]}
            if kind != "Buy":
                v = match_var(varbits, [l.strip() for l in LINK.findall(notes)], kind, plain(notes))
                if v:
                    r["varbit"] = varbits[v]
                    r["varbitName"] = v
            out.append(r)
    # points per task, by master: [task, 10th, 50th, 100th, 250th, 1000th] (the base amounts, before diary bonuses)
    pts = wiki.raw("Slayer reward point")
    table = pts[pts.find("{|"):pts.find("|}", pts.find("{|"))]
    masters = {}
    for cells in rows(table):
        if len(cells) < 7:
            continue
        nums = []
        for c in cells[1:7]:
            m = re.match(r"\s*([\d,]+)", plain(c))
            nums.append(int(m.group(1).replace(",", "")) if m else 0)
        for who in LINK.findall(cells[0]):
            masters[who.strip()] = nums
    res = {"generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "source": {"name": "OSRS Wiki, Slayer Rewards and Slayer reward point; RuneLite gameval VarbitID",
                      "url": "https://oldschool.runescape.wiki/w/Slayer_Rewards", "licence": "CC BY-NC-SA 3.0; BSD 2-Clause"},
           "rewards": out, "pointsPerTask": masters}
    json.dump(res, open(os.path.join(ROOT, "data", "slayer_rewards.json"), "w"), indent=0, ensure_ascii=False)
    print("wrote data/slayer_rewards.json:", len(out), "rewards,", sum(1 for r in out if "varbit" in r), "matched to a game variable,",
          len(masters), "masters")


if __name__ == "__main__":
    main()
