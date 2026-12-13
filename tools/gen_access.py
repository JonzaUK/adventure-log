#!/usr/bin/env python3
"""Work out what it takes to reach each Slayer location, and add it to data/slayer.json.

Source: the Shortest Path RuneLite plugin (github.com/Skretzo/shortest-path, BSD 2-Clause):
  - routing-components.bin: every walkable tile's routing component, plus the crossings
    that join components into land you can walk around (its "natural components");
  - transports/*.tsv: doors, shortcuts, boats, teleports... each with the quests, skills
    and game variables it needs.
Areas are nodes, transports are edges labelled with requirements. A search from
Lumbridge keeps, for each area, the smallest sets of requirements that get you there
(e.g. Morytania: {Priest in Peril}). Item costs (coins, runes, a pickaxe) are ignored:
they gate convenience, not access. Game variables are mapped to quests through Quest
Helper's QuestVarbits / QuestVarPlayer tables; any left over become "other" gates.
"""
import argparse, collections, glob, json, os, re, subprocess, sys, heapq
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_bosses import quest_index

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CACHE = os.path.join(ROOT, "tools", ".cache")
SP_REPO = "https://github.com/Skretzo/shortest-path.git"
SEED = (3221, 3218, 0)  # Lumbridge, as Shortest Path uses
# Network-wide gates Shortest Path applies in code (PathfinderConfig.refreshTransports), not in its tables
FILE_GATES = {"fairy_rings.tsv": [("q", "FAIRYTALE_II__CURE_A_QUEEN", "started")], "gnome_gliders.tsv": [("q", "THE_GRAND_TREE", "finished")],
              "magic_mushtrees.tsv": [("q", "BONE_VOYAGE", "finished")], "spirit_trees.tsv": [("q", "TREE_GNOME_VILLAGE", "finished")]}
# Leagues-only, house portals and restriction lists are not routes; item teleports are skipped because
# what an item needs (Ectophial -> Ghosts Ahoy, Max cape) is not in the table: they speed travel up
# but rarely open an area that cannot be walked or sailed to.
SKIP = {"seasonal_transports.tsv", "teleportation_portals_poh.tsv", "teleport_restrictions.tsv",
        "teleportation_items.tsv", "teleportation_boxes.tsv", "teleportation_tablets.tsv"}
MAX_LABELS, MAX_ATOMS = 4, 6

def pack(x, y, z): return (x & 0x7FFF) | ((y & 0x7FFF) << 15) | ((z & 3) << 30)

def varint(b, i):
    v = s = 0
    while True:
        c = b[i]; i += 1; v |= (c & 0x7F) << s; s += 7
        if c < 0x80: return v, i

def read_layer(path):
    b = open(path, "rb").read()
    assert b[:8] == b"RSPCOMP\0", "not a routing-components file"
    ver, i = varint(b, 8); assert ver == 2, f"unsupported layer version {ver}"
    i += 8  # collision fingerprint
    runs, i = varint(b, i); ncross, i = varint(b, i)
    lengths = np.empty(runs, np.int64); starts = np.empty(runs, np.int64); ids = np.empty(runs, np.int64)
    for k in range(runs): v, i = varint(b, i); lengths[k] = v + 1
    end = 0
    for k in range(runs): v, i = varint(b, i); starts[k] = end + v; end = starts[k] + lengths[k]
    for k in range(runs): ids[k], i = varint(b, i)
    cross = np.frombuffer(b, ">u4", ncross, i).astype(np.int64)
    return starts, lengths, ids, cross.reshape(-1, 2)

class Tiles:
    def __init__(self, starts, lengths, ids, cross):
        self.starts, self.lengths, self.ids = starts, lengths, ids
        parent = list(range(int(ids.max()) + 1))
        def root(a):
            while parent[a] != a: parent[a] = parent[parent[a]]; a = parent[a]
            return a
        for f, t in cross:
            a, b = self.routing(int(f)), self.routing(int(t))
            if a and b: parent[root(a)] = root(b)
        self.natural = [root(a) for a in range(len(parent))]
    def routing(self, tile):
        k = int(np.searchsorted(self.starts, tile, side="right")) - 1
        return int(self.ids[k]) if k >= 0 and tile - self.starts[k] < self.lengths[k] else 0
    def area(self, x, y, z):
        """Natural component of a tile, or of the nearest walkable tile within 3 (NPC pins can sit on blocked tiles)."""
        for r in range(4):
            for dx in range(-r, r + 1):
                for dy in range(-r, r + 1):
                    if max(abs(dx), abs(dy)) != r: continue
                    c = self.routing(pack(x + dx, y + dy, z))
                    if c: return self.natural[c]
        return 0

    def nearest(self, x, y, z, ok, radius=32):
        """Closest walkable tile (any floor, this one first) whose area passes ok(area): for Wiki pins with
        no floor given, or inside pens and rooms the route data does not reach. Returns (area, distance)."""
        for r in range(radius + 1):
            for zz in [z] + [p for p in range(4) if p != z]:
                for dx in range(-r, r + 1):
                    for dy in (range(-r, r + 1) if abs(dx) == r else (-r, r)):
                        c = self.routing(pack(x + dx, y + dy, zz))
                        if c and ok(self.natural[c]): return self.natural[c], r
        return 0, None

def var_quests(qh):
    """Quest Helper's varbit / varplayer ids -> quest key."""
    base = os.path.join(qh, "src/main/java/com/questhelper/questinfo")
    out = {}
    for f, kind in (("QuestVarbits.java", "b"), ("QuestVarPlayer.java", "p")):
        for name, vid in re.findall(r"^\s*([A-Z0-9_]+)\((\d+)\)", open(os.path.join(base, f)).read(), re.M):
            out[(kind, int(vid))] = re.sub(r"^QUEST_", "", name)
    return out

def parse_atoms(row, col, qidx, varq, quests, display):
    atoms = set()
    for qn in filter(None, (row.get(col.get("Quests", -1), "") or "").split(";")):
        k = qidx.get(qn.strip().lower())
        atoms.add(("q", k, "finished") if k else ("o", f"{qn.strip()} (quest)"))
    for sk in filter(None, (row.get(col.get("Skills", -1), "") or "").split(";")):
        m = re.fullmatch(r"\s*(\d+)\s+([A-Za-z ]+?)\s*", sk)
        if m and m.group(2) != "Combat" and int(m.group(1)) > 1: atoms.add(("s", m.group(2).title(), int(m.group(1))))
        elif m and m.group(2) == "Combat": atoms.add(("c", int(m.group(1))))
    for kind, c in (("b", "Varbits"), ("p", "VarPlayers")):
        for cond in filter(None, (row.get(col.get(c, -1), "") or "").split(";")):
            m = re.match(r"\s*(\d+)\s*([<>=!]+)\s*(\d+)", cond)
            if not m: continue
            q = varq.get((kind, int(m.group(1))))
            if q and q in quests: atoms.add(("q", q, "started"))
            else: atoms.add(("o", display or f"game state {c[:-1].lower()} {m.group(1)}"))
    return frozenset(atoms)

SPELLBOOK = 4070           # which spellbook is active: a free choice once its quest is done
HOUSE = {4744, 2187}      # house location / tele-to-house mode: depends on where the player put a house

def load_fixes():
    out = {}
    for line in open(os.path.join(ROOT, "tools", "access_fixes.tsv")):
        if line.startswith("#") or not line.strip(): continue
        name, q, state, _src = line.rstrip("\n").split("\t")
        out[name] = ("q", q, state)
    return out

def load_edges(sp, tiles, qidx, varq, quests, seed_area):
    fixes = load_fixes()
    edges = collections.defaultdict(list)  # area -> [(area, atoms, via)]
    hub_id = [-1]
    for path in sorted(glob.glob(os.path.join(sp, "src/main/resources/transports/*.tsv"))):
        fname = os.path.basename(path)
        if fname in SKIP: continue
        gate = frozenset(FILE_GATES.get(fname, []))
        header, hub = None, None
        lines = open(path, encoding="utf-8").read().split("\n")
        # A network with its own destination rows (fairy ring codes, "6: Prifddinas") says where you can
        # arrive and what that needs; without them every stop is also an exit.
        has_dest = any(l and not l.startswith("#") and l.split("\t")[0].strip() == "" and len(l.split("\t")) > 1
                       and re.fullmatch(r"\d+ \d+ \d+", l.split("\t")[1].strip()) for l in lines)
        for line in lines:
            line = line.rstrip("\n")
            if line.startswith("# Origin") or line.startswith("# Destination"):
                header = {h.strip(): i for i, h in enumerate(line[2:].split("\t"))}; continue
            if not header or line.startswith("#") or not line.strip(): continue
            cells = line.split("\t"); row = dict(enumerate(cells))
            vb = row.get(header.get("Varbits", -1), "") or ""
            vids = {int(v) for v in re.findall(r"(?:^|;)\s*(\d+)", vb)}
            if vids & HOUSE or "Respawn" in line: continue  # depends on a choice we cannot see
            if SPELLBOOK in vids:
                row[header["Varbits"]] = ";".join(c for c in vb.split(";") if not c.strip().startswith(f"{SPELLBOOK}"))
            def pt(name):
                v = row.get(header.get(name, -1), "").strip()
                m = re.fullmatch(r"(\d+) (\d+) (\d+)", v)
                return tuple(map(int, m.groups())) if m else None
            o, d = pt("Origin"), pt("Destination")
            disp = (row.get(header.get("Display info", -1)) or row.get(header.get("menuOption menuTarget objectID", -1)) or fname[:-4]).strip()
            atoms = parse_atoms(row, header, qidx, varq, quests, disp) | gate
            menu = (row.get(header.get("menuOption menuTarget objectID", -1)) or "").strip()
            if menu in fixes: atoms = atoms | {fixes[menu]}
            oa = tiles.area(*o) if o else None
            da = tiles.area(*d) if d else None
            if o and d:
                if oa and da and oa != da: edges[oa].append((da, atoms, disp))
            elif d and da:  # destination only: a teleport usable from anywhere, or the far end of a network
                if "Origin" in header:  # network (fairy ring codes): reached from the hub
                    hub = hub or f"hub:{fname}"; edges[hub].append((da, atoms, disp))
                else:
                    edges[seed_area].append((da, atoms, disp))
            elif o and oa:  # origin only: a network stop (fairy ring, spirit tree): usable both ways
                hub = hub or f"hub:{fname}"
                edges[oa].append((hub, atoms, disp))
                if not has_dest: edges[hub].append((oa, atoms, disp))
    return edges

def dominates(a, b):
    """a needs no more than b."""
    sa = {x[1]: x[2] for x in a if x[0] == "s"}; sb = {x[1]: x[2] for x in b if x[0] == "s"}
    if any(sb.get(k, 0) < v for k, v in sa.items()): return False
    ca = max([x[1] for x in a if x[0] == "c"], default=0); cb = max([x[1] for x in b if x[0] == "c"], default=0)
    if ca > cb: return False
    return {x for x in a if x[0] in "qo"} <= {x for x in b if x[0] in "qo"}

def merge(a, b):
    out = {x for x in a | b if x[0] in "qo"}
    sk = {}
    for x in a | b:
        if x[0] == "s": sk[x[1]] = max(sk.get(x[1], 0), x[2])
    out |= {("s", k, v) for k, v in sk.items()}
    c = max([x[1] for x in a | b if x[0] == "c"], default=0)
    if c: out.add(("c", c))
    # a finished quest covers having started it
    out -= {("q", x[1], "started") for x in out if x[0] == "q" and x[2] == "started" and ("q", x[1], "finished") in out}
    return frozenset(out)

def search(edges, seed):
    labels = collections.defaultdict(list)
    labels[seed] = [frozenset()]
    heap = [(0, 0, seed, frozenset())]; n = 0
    while heap:
        size, _, node, lab = heapq.heappop(heap)
        if lab not in labels[node]: continue
        for to, atoms, _via in edges.get(node, ()):
            new = merge(lab, atoms)
            if len(new) > MAX_ATOMS: continue
            cur = labels[to]
            if any(dominates(c, new) for c in cur): continue
            cur[:] = [c for c in cur if not dominates(new, c)]
            if len(cur) >= MAX_LABELS: continue
            cur.append(new); n += 1
            heapq.heappush(heap, (len(new), n, to, new))
    return labels

def to_req(atoms, quests):
    out = []
    for a in sorted(atoms, key=str):
        if a[0] == "q": out.append({"type": "quest", "quest": a[1]} | ({"state": "started"} if a[2] == "started" else {}))
        elif a[0] == "s": out.append({"type": "skill", "skill": a[1], "level": a[2]})
        elif a[0] == "c": out.append({"type": "combat", "level": a[1]})
        else: out.append({"type": "other", "text": a[1]})
    return out

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--sp"); ap.add_argument("--qh"); o = ap.parse_args()
    sp = o.sp or os.path.join(CACHE, "shortest-path")
    if not o.sp and not os.path.isdir(sp): subprocess.run(["git", "clone", "-q", "--depth", "1", SP_REPO, sp], check=True)
    qh = o.qh or os.path.join(CACHE, "quest-helper")
    commit = subprocess.run(["git", "-C", sp, "rev-parse", "HEAD"], capture_output=True, text=True).stdout.strip()
    quests = json.load(open(os.path.join(ROOT, "data", "quests.json")))["quests"]
    qidx, varq = quest_index(quests), var_quests(qh)
    tiles = Tiles(*read_layer(os.path.join(sp, "src/main/resources/routing-components.bin")))
    seed = tiles.area(*SEED)
    edges = load_edges(sp, tiles, qidx, varq, quests, seed)
    labels = search(edges, seed)
    print(f"{len(set(tiles.natural))} areas, {sum(len(v) for v in edges.values())} transport edges, {len(labels)} areas reachable")

    path = os.path.join(ROOT, "data", "slayer.json")
    data = json.load(open(path)); unknown = 0
    approx = 0
    for t in data["tasks"].values():
        for loc in t["locations"]:
            loc.pop("accessApprox", None)
            areas = collections.Counter(a for a in (tiles.area(x, y, loc.get("plane", 0)) for x, y in loc["pins"]) if a in labels)
            if areas:
                area = areas.most_common(1)[0][0]
            elif loc["pins"]:
                x, y = loc["pins"][0]
                area, dist = tiles.nearest(x, y, loc.get("plane", 0), lambda a: a in labels)
                if area:
                    loc["accessApprox"] = True  # judged from the nearest place the route data reaches
                    approx += 1
            else:
                area = 0
            labs = labels.get(area) if area else None
            loc["access"] = None if labs is None else [to_req(l, quests) for l in sorted(labs, key=len)]
            if labs is None: unknown += 1
    data["access"] = {"source": "Shortest Path RuneLite plugin (BSD 2-Clause)", "url": "https://github.com/Skretzo/shortest-path", "commit": commit,
                      "note": "Each location lists alternative sets of requirements; any one set opens a route from Lumbridge. [] means freely reachable."}
    json.dump(data, open(path, "w"), indent=0, ensure_ascii=False)
    print(f"added access to data/slayer.json; {approx} judged from the nearest reachable place, {unknown} unknown")

if __name__ == "__main__":
    main()
