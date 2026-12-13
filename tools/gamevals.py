"""Game variable ids: RuneLite's gameval tables (VarbitID / VarPlayerID, BSD 2-Clause) and the
Quest Helper names that point at them (QuestVarbits / QuestVarPlayer)."""
import os, re, time, urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CACHE = os.path.join(ROOT, "tools", ".cache", "gameval")
BASE = "https://raw.githubusercontent.com/runelite/runelite/master/runelite-api/src/main/java/net/runelite/api/gameval/"

def _source(name):
    os.makedirs(CACHE, exist_ok=True)
    path = os.path.join(CACHE, name + ".java")
    if not os.path.exists(path) or time.time() - os.path.getmtime(path) > 24 * 3600:
        with urllib.request.urlopen(BASE + name + ".java", timeout=60) as r: open(path, "wb").write(r.read())
    return open(path, encoding="utf-8").read()

def table(name):
    """VarbitID or VarPlayerID: constant name -> id."""
    return {k: int(v) for k, v in re.findall(r"public static final int (\w+) = (\d+);", _source(name))}

def quest_vars(qh):
    """Quest Helper's QuestVarbits / QuestVarPlayer constant -> ("varbit" | "varp", id)."""
    tables = {"VarbitID": table("VarbitID"), "VarPlayerID": table("VarPlayerID")}
    base = os.path.join(qh, "src/main/java/com/questhelper/questinfo")
    out = {}
    for f, kind in (("QuestVarbits.java", "varbit"), ("QuestVarPlayer.java", "varp")):
        for name, arg in re.findall(r"^\s*([A-Z0-9_]+)\(([^)]*)\)", open(os.path.join(base, f)).read(), re.M):
            arg = arg.strip()
            if arg.isdigit(): out[(f[:-5], name)] = (kind, int(arg))
            else:
                m = re.fullmatch(r"(VarbitID|VarPlayerID)\.(\w+)", arg)
                if m and m.group(2) in tables[m.group(1)]:
                    out[(f[:-5], name)] = ("varbit" if m.group(1) == "VarbitID" else "varp", tables[m.group(1)][m.group(2)])
    return out
