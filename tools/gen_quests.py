#!/usr/bin/env python3
"""Generate data/quests.json from Quest Helper's source code.

Quest Helper (github.com/Zoinkwiz/quest-helper, BSD 2-Clause, (c) Zoinkwiz and
contributors) declares each quest's requirements in getGeneralRequirements().
This script reads that Java source (it does not build or run it), and turns
every requirement into a JSON node. Quest names and ids come from RuneLite's
Quest enum (github.com/runelite/runelite, BSD 2-Clause).

Usage:  python3 tools/gen_quests.py [--qh PATH_TO_CHECKOUT] [--ref BRANCH]
Rerun it whenever Quest Helper updates. Unparsed requirements are reported and
kept in the output as {"type": "unparsed"} so nothing is silently dropped.
"""
import argparse, json, os, re, subprocess, sys, urllib.request, datetime, glob
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gamevals

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CACHE = os.path.join(ROOT, "tools", ".cache")
QH_REPO = "https://github.com/Zoinkwiz/quest-helper.git"
RL_QUEST = "https://raw.githubusercontent.com/runelite/runelite/master/runelite-api/src/main/java/net/runelite/api/Quest.java"
KINDS = {"F2P": "quest", "P2P": "quest", "MINIQUEST": "miniquest", "ACHIEVEMENT_DIARY": "diary"}

# ---------------------------------------------------------------- tiny Java expression parser
TOK = re.compile(r'\s*(?:(//[^\n]*)|(/\*.*?\*/)|("(?:\\.|[^"\\])*")|(\'(?:\\.|[^\'\\])*\')|(\d[\d_]*[lLfFdD]?)|([A-Za-z_$][\w$]*)|(->|::|&&|\|\||[-+*/%<>=!]=?|[(){}\[\],.;?:@]))', re.S)

def tokenize(s):
    out, i = [], 0
    while i < len(s):
        m = TOK.match(s, i)
        if not m:
            if s[i:].strip() == "": break
            raise ValueError("tokenize at: " + s[i:i + 40])
        i = m.end()
        if m.group(1) or m.group(2): continue
        if m.group(3): out.append(("str", json.loads(m.group(3).replace("\\'", "'"))))
        elif m.group(4): out.append(("chr", m.group(4)))
        elif m.group(5): out.append(("num", int(re.sub(r"[_lLfFdD]", "", m.group(5)))))
        elif m.group(6): out.append(("id", m.group(6)))
        else: out.append(("op", m.group(7)))
    return out

class P:
    def __init__(self, toks): self.t, self.i = toks, 0
    def peek(self, k=0): return self.t[self.i + k] if self.i + k < len(self.t) else ("eof", None)
    def take(self, v=None):
        tok = self.peek()
        if v is not None and tok[1] != v: raise ValueError(f"expected {v} got {tok}")
        self.i += 1; return tok
    def expr(self):
        left = self.unary()
        while self.peek() == ("op", "+"):
            self.take(); right = self.unary(); left = {"k": "plus", "a": left, "b": right}
        if self.peek() == ("op", "?"):  # ternary: keep both, mark unknown
            self.take(); a = self.expr(); self.take(":"); b = self.expr(); return {"k": "ternary", "a": a, "b": b}
        return left
    def unary(self):
        if self.peek() == ("op", "-"): self.take(); e = self.unary(); return {"k": "num", "v": -e["v"]} if e["k"] == "num" else e
        if self.peek() == ("op", "!"): self.take(); return {"k": "not", "a": self.unary()}
        return self.postfix(self.primary())
    def args(self):
        self.take("("); a = []
        while self.peek() != ("op", ")"):
            a.append(self.expr())
            if self.peek() == ("op", ","): self.take()
        self.take(")"); return a
    def primary(self):
        kind, v = self.take()
        if kind == "str": return {"k": "str", "v": v}
        if kind == "num": return {"k": "num", "v": v}
        if kind == "op" and v == "(":
            e = self.expr(); self.take(")"); return e
        if kind == "id" and v == "new":
            name = self.take()[1]
            while self.peek() == ("op", "."): self.take(); name = self.take()[1]
            if self.peek() == ("op", "<"):  # generics
                depth = 0
                while True:
                    t = self.take()[1]; depth += t == "<"; depth -= t == ">"
                    if depth == 0: break
            return {"k": "new", "t": name, "args": self.args()}
        if kind == "id":
            if v in ("true", "false"): return {"k": "bool", "v": v == "true"}
            if v == "null": return {"k": "null"}
            return {"k": "ref", "v": v}
        raise ValueError(f"unexpected {kind} {v}")
    def postfix(self, e):
        while self.peek() == ("op", "."):
            self.take(); name = self.take()[1]
            if self.peek() == ("op", "("):
                e = {"k": "call", "on": e, "m": name, "args": self.args()}
            else:
                e = {"k": "ref", "v": (e["v"] + "." + name) if e["k"] == "ref" else name, "on": e}
        if e["k"] == "ref" and self.peek() == ("op", "("):
            e = {"k": "call", "on": None, "m": e["v"], "args": self.args()}
            return self.postfix(e)
        return e

def parse_expr(src): p = P(tokenize(src)); e = p.expr(); return e

def balanced(s, start, open_ch="(", close_ch=")"):
    """Return index just past the bracket that closes the one at s[start]; skips strings/comments."""
    depth, i = 0, start
    while i < len(s):
        c = s[i]
        if s.startswith("//", i): i = s.index("\n", i); continue
        if s.startswith("/*", i): i = s.index("*/", i) + 2; continue
        if c == '"':
            i += 1
            while s[i] != '"': i += 2 if s[i] == "\\" else 1
        elif c == "'":
            i += 1
            while s[i] != "'": i += 2 if s[i] == "\\" else 1
        elif c == open_ch: depth += 1
        elif c == close_ch:
            depth -= 1
            if depth == 0: return i + 1
        i += 1
    raise ValueError("unbalanced")

def split_top(s, sep=","):
    parts, depth, cur, i = [], 0, "", 0
    while i < len(s):
        c = s[i]
        if c == '"':
            j = i + 1
            while s[j] != '"': j += 2 if s[j] == "\\" else 1
            cur += s[i:j + 1]; i = j + 1; continue
        if c in "([{": depth += 1
        if c in ")]}": depth -= 1
        if c == sep and depth == 0: parts.append(cur); cur = ""
        else: cur += c
        i += 1
    if cur.strip(): parts.append(cur)
    return parts

# ---------------------------------------------------------------- source readers
def read_rl_quests():
    os.makedirs(CACHE, exist_ok=True)
    path = os.path.join(CACHE, "Quest.java")
    req = urllib.request.Request(RL_QUEST, headers={"User-Agent": "osrs-adventure-planner data generator"})
    with urllib.request.urlopen(req, timeout=60) as r: open(path, "wb").write(r.read())
    src = open(path).read()
    return {m.group(1): {"id": int(m.group(2)), "name": json.loads(m.group(3))}
            for m in re.finditer(r'^\s*([A-Z0-9_]+)\((\d+),\s*("(?:\\.|[^"\\])*")\)', src, re.M)}

def read_enum(qh):
    src = open(os.path.join(qh, "src/main/java/com/questhelper/questinfo/QuestHelperQuest.java")).read()
    body = src[src.index("{", src.index("public enum QuestHelperQuest")) + 1:]
    body = body[:body.index(";\n")]  # constants end at the first top-level ';'
    out = []
    for m in re.finditer(r"^\t([A-Z0-9_]+)\(", body, re.M):
        end = balanced(body, m.end() - 1)
        args = [a.strip() for a in split_top(body[m.end():end - 1])]
        helper = re.match(r"new (\w+)\(", args[0])
        rl = next((re.match(r"Quest\.(\w+)", a).group(1) for a in args if a.startswith("Quest.")), None)
        lit = next((json.loads(a) for a in args if a.startswith('"')), None)
        typ = next((a.split(".")[-1] for a in args if a.startswith("QuestDetails.Type.")), None)
        diff = next((a.split(".")[-1] for a in args if a.startswith("QuestDetails.Difficulty.")), None)
        num = next((int(a) for a in args[1:3] if re.fullmatch(r"\d+", a)), None)
        var = next((tuple(a.split(".")) for a in args if re.fullmatch(r"(QuestVarbits|QuestVarPlayer)\.\w+", a)), None)
        done = None  # the value the game variable reaches once the quest or diary is complete
        if var:
            i = args.index(".".join(var))
            done = int(args[i + 1]) if i + 1 < len(args) and re.fullmatch(r"\d+", args[i + 1]) else None
        out.append({"enum": m.group(1), "helper": helper.group(1) if helper else None, "rl": rl,
                    "literal": lit, "type": typ, "difficulty": diff, "num": num, "var": var, "doneValue": done})
    return out

def strip_comments(s):
    return re.sub(r'("(?:\\.|[^"\\])*")|//[^\n]*|/\*.*?\*/', lambda m: m.group(1) or "", s, flags=re.S)

def method_body(src, name):
    m = re.search(r"\b" + name + r"\s*\(\s*\)\s*\{", src)
    if not m: return None
    return src[m.end() - 1:balanced(src, m.end() - 1, "{", "}")]

def req_exprs(body, src):
    """All requirement expressions a getGeneralRequirements() body contributes."""
    exprs = []
    for m in re.finditer(r"\.add\(|(?:List\.of|Arrays\.asList|Collections\.singletonList|ImmutableList\.of|(?:QuestUtil\.)?toArrayList|new ArrayList<>)\(", body):
        start = m.end() - 1
        inner = body[start + 1:balanced(body, start) - 1]
        if not inner.strip(): continue
        if m.group(0).startswith("new ArrayList"):  # new ArrayList<>(List.of(...)) handled by List.of
            continue
        exprs += [e.strip() for e in split_top(inner)]
    # `return someField;` with the field filled elsewhere
    ret = re.search(r"return\s+(\w+)\s*;", body)
    if not exprs and ret and ret.group(1) not in ("null",):
        fld = ret.group(1)
        for m in re.finditer(r"\b" + fld + r"\s*\.add\(", src):
            exprs.append(src[m.end():balanced(src, m.end() - 1) - 1].strip())
    return exprs

def resolve_var(name, src, depth=0):
    """Find `name = <expr>;` in the file and parse it."""
    if depth > 4: return None
    m = re.search(r"(?<![\w.])" + re.escape(name) + r"\s*=\s*(?!=)", src)
    if not m: return None
    i, depth_p = m.end(), 0
    j = i
    while True:  # read to top-level ';'
        c = src[j]
        if c == '"':
            j += 1
            while src[j] != '"': j += 2 if src[j] == "\\" else 1
        elif c in "([{": depth_p += 1
        elif c in ")]}": depth_p -= 1
        elif c == ";" and depth_p == 0: break
        j += 1
    return parse_expr(src[i:j])

# ---------------------------------------------------------------- AST -> requirement node
SKILL_NAMES = {s.upper(): s for s in ["Attack", "Strength", "Defence", "Ranged", "Prayer", "Magic", "Runecraft", "Construction",
                                      "Hitpoints", "Agility", "Herblore", "Thieving", "Crafting", "Fletching", "Slayer", "Hunter",
                                      "Mining", "Smithing", "Fishing", "Cooking", "Firemaking", "Woodcutting", "Farming", "Sailing"]}

def text_of(e):
    if e is None: return None
    if e["k"] == "str": return e["v"]
    if e["k"] == "plus":
        a, b = text_of(e["a"]), text_of(e["b"])
        return None if a is None or b is None else a + b
    if e["k"] == "num": return str(e["v"])
    return None

def last(ref): return ref["v"].split(".")[-1] if ref and ref["k"] == "ref" else None

class Ctx:
    def __init__(self, src, enum_names, problems, where):
        self.src, self.enum_names, self.problems, self.where = src, enum_names, problems, where

def to_node(e, ctx, raw=None):
    # strip fluent decorators like .isNotConsumed(), .equipped(), .setTooltip(...)
    while e["k"] == "call" and e["on"] is not None:
        e = e["on"]
    if e["k"] == "ref":
        r = resolve_var(e["v"], ctx.src)
        if r is None:
            ctx.problems.append(f"{ctx.where}: unresolved variable {e['v']}")
            return {"type": "unparsed", "src": e["v"]}
        return to_node(r, ctx, raw=e["v"])
    if e["k"] == "call" and e["m"] in ("and", "or", "nor"):  # LogicHelper.and(...)
        return {"type": "all" if e["m"] == "and" else "any", "of": [to_node(a, ctx) for a in e["args"]]}
    if e["k"] != "new":
        ctx.problems.append(f"{ctx.where}: unsupported expression {raw or e}")
        return {"type": "unparsed", "src": raw or str(e)[:120]}
    t, a = e["t"], e["args"]
    texts = [text_of(x) for x in a if text_of(x) is not None and x["k"] != "num"]
    note = texts[0] if texts else None
    if t == "QuestRequirement":
        q = last(a[0])
        node = {"type": "quest", "quest": q}
        if len(a) > 1 and last(a[1]) in ("STARTED", "IN_PROGRESS"): node["state"] = "started"
        elif len(a) > 1 and a[1]["k"] == "num": node["state"] = "partial"; node["var"] = a[1]["v"]
        if note: node["text"] = note
        if q not in ctx.enum_names: ctx.problems.append(f"{ctx.where}: unknown quest {q}")
        return node
    if t == "SkillRequirement":
        node = {"type": "skill", "skill": SKILL_NAMES.get(last(a[0]), last(a[0])), "level": a[1]["v"]}
        if len(a) > 2 and a[2]["k"] == "bool": node["boostable"] = a[2]["v"]
        if len(a) > 2 and last(a[2]) and last(a[2]) != "GREATER_EQUAL": node["op"] = last(a[2])
        if note: node["text"] = note
        return node
    if t == "QuestPointRequirement": return {"type": "qp", "amount": a[0]["v"]}
    if t == "CombatLevelRequirement": return {"type": "combat", "level": a[0]["v"]}
    if t == "PrayerPointRequirement": return {"type": "other", "text": f"{a[0]['v']} prayer points", "blocking": False}
    if t == "SpellbookRequirement": return {"type": "other", "text": f"On the {last(a[0]).title()} spellbook", "blocking": False}
    if t == "IronmanRequirement": return {"type": "ironman", "is": a[0]["v"] if a else True}
    if t in ("FreeInventorySlotRequirement", "FreePortTaskSlotsRequirement"):
        return {"type": "other", "text": note or "Free inventory space", "blocking": False}
    if t in ("ComplexRequirement", "Conditions"):
        logic = next((last(x) for x in a if last(x) in ("OR", "AND", "NOR", "NAND", "XOR")), "AND")
        kids = [to_node(x, ctx) for x in a if x["k"] in ("new", "ref", "call") and last(x) not in ("OR", "AND", "NOR", "NAND", "XOR")]
        node = {"type": "any" if logic == "OR" else "all", "of": kids}
        if logic not in ("OR", "AND"): node["logic"] = logic
        if note: node["text"] = note
        return node
    if t in ("VarbitRequirement", "VarplayerRequirement"):
        ids = [last(x) or (last(x.get("on")) if x["k"] == "call" else None) for x in a]
        if "VM_KUDOS" in ids:
            return {"type": "kudos", "amount": next(x["v"] for x in a if x["k"] == "num" and x["v"] > 1)}
        return {"type": "other", "text": note or f"{t} {ids[0]}"}
    if t == "ItemRequirement":
        return {"type": "other" if len(a) > 1 and a[1]["k"] == "num" and a[1]["v"] == -1 else "item", "text": note or "item"}
    if t == "WarriorsGuildAccessRequirement":
        return {"type": "any", "text": "Warriors' Guild access (Attack + Strength 130, or 99 in either)",
                "of": [{"type": "skillsum", "skills": ["Attack", "Strength"], "level": 130},
                       {"type": "skill", "skill": "Attack", "level": 99}, {"type": "skill", "skill": "Strength", "level": 99}]}
    if note: return {"type": "other", "text": note, "class": t}
    ctx.problems.append(f"{ctx.where}: no handler for {t}")
    return {"type": "unparsed", "src": t}

# ---------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--qh", help="existing Quest Helper checkout (default: clone into tools/.cache)")
    ap.add_argument("--ref", default="master")
    ap.add_argument("--out", default=os.path.join(ROOT, "data", "quests.json"))
    o = ap.parse_args()
    qh = o.qh or os.path.join(CACHE, "quest-helper")
    if not o.qh:
        if os.path.isdir(qh):
            subprocess.run(["git", "-C", qh, "fetch", "--depth", "1", "origin", o.ref], check=True)
            subprocess.run(["git", "-C", qh, "checkout", "-q", "FETCH_HEAD"], check=True)
        else:
            subprocess.run(["git", "clone", "-q", "--depth", "1", "--branch", o.ref, QH_REPO, qh], check=True)
    commit = subprocess.run(["git", "-C", qh, "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()

    rl = read_rl_quests()
    enum = read_enum(qh)
    qvars = gamevals.quest_vars(qh)
    names = {e["enum"] for e in enum}
    files = {os.path.basename(f)[:-5]: f for f in glob.glob(os.path.join(qh, "src/main/java/com/questhelper/helpers/**/*.java"), recursive=True)}
    problems, nodes = [], {}
    for e in enum:
        kind = KINDS.get(e["type"])
        if not kind: continue
        name = e["literal"] or rl.get(e["rl"], {}).get("name")
        game = rl.get(e["rl"], {}).get("name")
        if e["literal"] and e["literal"].startswith("RFD - "):  # RFD sub-quests have their own RuneLite entries
            suffix = e["literal"][6:].replace("Start", "Another Cook's Quest").replace("Finale", "Culinaromancer")
            hit = next((v for v in rl.values() if v["name"].startswith("Recipe for Disaster - ") and v["name"][22:].replace("&", "").split() == suffix.replace("&", "").split()), None)
            if hit: game = hit["name"]
        if not name: problems.append(f"{e['enum']}: no display name"); name = e["enum"].replace("_", " ").title()
        node = {"name": name, "kind": kind, "members": e["type"] != "F2P", "difficulty": (e["difficulty"] or "").title() or None}
        if kind == "diary": node["difficulty"] = name.split()[-2] if name.endswith("Diary") else None
        if e["rl"] in rl: node["gameId"] = rl[e["rl"]]["id"]
        elif e["var"] and e["doneValue"] is not None:  # not in RuneLite's Quest enum: read its variable instead
            v = qvars.get(e["var"])
            if v: node["doneVar"] = {"kind": v[0], "id": v[1], "value": e["doneValue"]}
            else: problems.append(f"{e['enum']}: game variable {'.'.join(e['var'])} not found")
        if game and game != name: node["gameName"] = game  # name the game/WikiSync use
        src = open(files[e["helper"]]).read() if e["helper"] in files else None
        reqs = []
        if src is None: problems.append(f"{e['enum']}: helper source {e['helper']} not found")
        else:
            body = method_body(src, "getGeneralRequirements")
            if body: body = strip_comments(body)
            ctx = Ctx(src, names, problems, e["enum"])
            xs = req_exprs(body, src) if body else []
            if body and not xs and "Requirement" in body.replace("List<Requirement>", ""):
                problems.append(f"{e['enum']}: method mentions requirements but none were extracted")
            for x in xs:
                try: reqs.append(to_node(parse_expr(x), ctx, raw=x))
                except Exception as ex:
                    problems.append(f"{e['enum']}: parse error {ex} in {x[:80]}"); reqs.append({"type": "unparsed", "src": x[:200]})
            node["helperFile"] = os.path.relpath(files[e["helper"]], qh)
            qpb = method_body(src, "getQuestPointReward")
            m = qpb and re.search(r"QuestPointReward\((\d+)\)", qpb)
            if m: node["qpReward"] = int(m.group(1))
        node["requires"] = reqs
        nodes[e["enum"]] = node

    # Quests Quest Helper splits into variants (Shield of Arrav: one helper per gang) become one
    # canonical node; requirement edges to any variant are pointed at it.
    by_game = {}
    for k, n in nodes.items():
        if n.get("gameName") and not n["name"].startswith("RFD - "): by_game.setdefault(n["gameName"], []).append(k)
    for game, keys in by_game.items():
        canon = next(rk for rk, rv in rl.items() if rv["name"] == game)
        first = nodes[keys[0]]
        if canon in nodes: continue
        reqs = [nodes[k]["requires"] for k in keys]
        nodes[canon] = {"name": game, "kind": first["kind"], "members": first["members"], "difficulty": first["difficulty"],
                        "gameId": first.get("gameId"), "variants": keys,
                        "requires": reqs[0] if all(r == reqs[0] for r in reqs) else [{"type": "any", "of": [{"type": "quest", "quest": k} for k in keys]}]}
        if "qpReward" in first: nodes[canon]["qpReward"] = first["qpReward"]
        for k in keys: nodes[k]["variantOf"] = canon; nodes[k]["hidden"] = True
        def redirect(rs):
            for r in rs:
                if r["type"] == "quest" and r["quest"] in keys: r["quest"] = canon
                redirect(r.get("of", []))
        for k, n in nodes.items():
            if k != canon and k not in keys: redirect(n["requires"])

    # flag dangling quest edges (e.g. a requirement on a type we skipped)
    def walk(rs):
        for r in rs:
            if r["type"] == "quest" and r["quest"] not in nodes: problems.append(f"edge to non-exported {r['quest']}")
            walk(r.get("of", []))
    for n in nodes.values(): walk(n["requires"])

    out = {"generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "source": {"name": "Quest Helper", "url": "https://github.com/Zoinkwiz/quest-helper", "commit": commit,
                      "licence": "BSD-2-Clause", "copyright": "Copyright (c) 2020, Zoinkwiz"},
           "names": {"name": "RuneLite Quest enum", "url": "https://github.com/runelite/runelite", "licence": "BSD-2-Clause"},
           "quests": nodes, "problems": problems}
    os.makedirs(os.path.dirname(o.out), exist_ok=True)
    json.dump(out, open(o.out, "w"), indent=1, ensure_ascii=False)
    by = {}
    for n in nodes.values(): by[n["kind"]] = by.get(n["kind"], 0) + 1
    print(f"wrote {o.out}: {by} from quest-helper@{commit[:10]}")
    print(f"{len(problems)} problems" + (":" if problems else ""))
    for p in problems: print("  -", p)

if __name__ == "__main__":
    main()
