// Prints the generated route for big quest chains and diffs it against the
// hand-typed prototype data (web/prototype.html) so disagreements stand out.
const fs = require("fs"), path = require("path");
const P = require("../web/planner.js");
const data = JSON.parse(fs.readFileSync(path.join(__dirname, "../data/quests.json")));
const html = fs.readFileSync(path.join(__dirname, "../web/prototype.html"), "utf8");
const proto = eval("(" + html.match(/const Q=(\{[\s\S]*?\n\});/)[1] + ")");
const byName = {}; for (const k in data.quests) if (!data.quests[k].hidden) byName[data.quests[k].name] = k;
const alias = { "Desert Treasure II": "Desert Treasure II - The Fallen Empire" };
const key = (n) => byName[alias[n] || n];
const goals = process.argv.slice(2).length ? process.argv.slice(2) : ["Dragon Slayer II", "Song of the Elves", "Desert Treasure II"];
for (const g of goals) {
  const r = P.plan(data, { name: g, quest: key(g) }, { levels: {}, done: {} });
  console.log(`\n=== ${g}: ${r.quests.length} quests`);
  console.log(r.quests.map((e) => e.name + (e.mode === "start" ? " (start)" : "")).join(" > "));
  console.log("Skills:", r.skills.map((s) => `${s.skill} ${s.level}${s.boostable ? "b" : ""}`).join(", "));
  console.log("QP:", r.qp && r.qp.need, " Combat:", r.combat && r.combat.need);
  console.log("Other:", r.others.map((o) => o.text + " [" + o.why + "]").join(" | ") || "-");
  console.log("Choices:", r.choices.map((o) => o.text + " [" + o.why + "]").join(" | ") || "-");
  // diff against the prototype, per quest present in both
  for (const n in proto) {
    const k = key(n); if (!k || !r.quests.find((e) => e.key === k)) continue;
    const gen = data.quests[k].requires, pr = proto[n];
    const gq = new Set(gen.filter((x) => x.type === "quest").map((x) => data.quests[x.quest].name));
    const pq = new Set((pr.p || []).map((x) => data.quests[key(x)] ? data.quests[key(x)].name : x));
    const gs = Object.fromEntries(gen.filter((x) => x.type === "skill").map((x) => [x.skill, x.level]));
    const diffs = [];
    for (const x of pq) if (!gq.has(x)) diffs.push(`prototype-only prereq ${x}`);
    for (const x of gq) if (!pq.has(x)) diffs.push(`generated-only prereq ${x}`);
    for (const s of new Set([...Object.keys(gs), ...Object.keys(pr.s || {})])) if (gs[s] !== (pr.s || {})[s]) diffs.push(`${s}: gen ${gs[s] ?? "-"} vs proto ${(pr.s || {})[s] ?? "-"}`);
    const gqp = (gen.find((x) => x.type === "qp") || {}).amount; if ((gqp || 0) !== (pr.qp || 0)) diffs.push(`QP gen ${gqp} vs proto ${pr.qp}`);
    if (diffs.length) console.log(`  ~ ${n}: ${diffs.join("; ")}`);
  }
}
