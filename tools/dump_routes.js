// Writes the web planner's quest order for every quest, from a fresh account, so the plugin's
// Java port can be tested against it (src/test/java/.../PlannerTest.java).
const fs = require("fs"), path = require("path");
const P = require("../web/planner.js");
const root = path.join(__dirname, "..");
const data = { quests: JSON.parse(fs.readFileSync(path.join(root, "data/quests.json"))).quests };
const acc = { levels: {}, done: {}, started: {}, qp: null, ironman: false, kudos: null };
const out = {};
for (const k of Object.keys(data.quests).sort()) {
  if (data.quests[k].hidden) continue;
  const r = P.plan(data, { name: data.quests[k].name, quest: k }, acc);
  out[k] = { quests: r.quests.map((q) => q.key), skills: Object.fromEntries(r.skills.map((s) => [s.skill, s.level])) };
}
fs.writeFileSync(path.join(root, "tests/fixtures/routes_fresh_account.json"), JSON.stringify(out));
console.log(`wrote routes for ${Object.keys(out).length} quests`);
