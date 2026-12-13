// node --test tests/   (Node 18+). Checks generated data, the planner and the account parsers.
const test = require("node:test"), assert = require("node:assert");
const fs = require("fs"), path = require("path");
const P = require("../web/planner.js"), A = require("../web/account.js");
const L = (f) => JSON.parse(fs.readFileSync(path.join(__dirname, "..", f)));
const data = { quests: L("data/quests.json").quests, bosses: L("data/bosses.json").bosses, items: L("data/items.json").items, prices: L("data/prices.json").prices };
const key = (name) => Object.keys(data.quests).find((k) => data.quests[k].name === name && !data.quests[k].hidden);
const none = { levels: {}, done: {} };
const names = (r) => r.quests.map((e) => e.name);

test("every quest edge resolves and the graph has no cycles", () => {
  const state = {};
  const visit = (k, stack) => {
    if (state[k] === 2) return; assert.notStrictEqual(state[k], 1, "cycle through " + stack.join(" > "));
    state[k] = 1;
    const walk = (rs) => rs.forEach((r) => { if (r.type === "quest") { assert.ok(data.quests[r.quest], `${k} -> ${r.quest}`); visit(r.quest, stack.concat(r.quest)); } walk(r.of || []); });
    walk(data.quests[k].requires); state[k] = 2;
  };
  Object.keys(data.quests).forEach((k) => visit(k, [k]));
});

test("for every quest, prerequisites come before the quests that need them", () => {
  for (const k in data.quests) {
    const r = P.plan(data, { name: k, quest: k }, none), pos = new Map(r.quests.map((e, i) => [e.key, i]));
    for (const e of r.quests) for (const q of data.quests[e.key].requires.filter((x) => x.type === "quest")) {
      if (pos.has(q.quest)) assert.ok(pos.get(q.quest) < pos.get(e.key), `${data.quests[q.quest].name} after ${e.name} in ${k}`);
    }
    assert.strictEqual(r.quests[r.quests.length - 1].key, k);
  }
});

test("Dragon Slayer II chain (checked against the Wiki's quest page)", () => {
  const r = P.plan(data, { name: "DS2", quest: "DRAGON_SLAYER_II" }, none);
  for (const q of ["Legends' Quest", "Dream Mentor", "A Tail of Two Cats", "Animal Magnetism", "Ghosts Ahoy", "Bone Voyage", "Client of Kourend",
    "Lunar Diplomacy", "Heroes' Quest", "Shilo Village", "Underground Pass", "Family Crest", "Eadgar's Ruse"]) assert.ok(names(r).includes(q), q);
  const sk = Object.fromEntries(r.skills.map((s) => [s.skill, s.level]));
  assert.deepStrictEqual([sk.Magic, sk.Smithing, sk.Mining, sk.Crafting, sk.Thieving], [75, 70, 68, 62, 60]);
  assert.strictEqual(r.qp.need, 200); assert.strictEqual(r.combat.need, 85);
});

test("Song of the Elves needs Druidic Ritual (implied by 70 Herblore)", () => {
  const r = P.plan(data, { name: "SotE", quest: "SONG_OF_THE_ELVES" }, none);
  for (const q of ["Mourning's End Part II", "Making History", "Regicide", "Roving Elves", "Druidic Ritual"]) assert.ok(names(r).includes(q), q);
  for (const s of ["Agility", "Construction", "Farming", "Herblore", "Hunter", "Mining", "Smithing", "Woodcutting"])
    assert.strictEqual(r.skills.find((x) => x.skill === s).level, 70, s);
});

test("Desert Treasure II chain", () => {
  const r = P.plan(data, { name: "DT2", quest: "DESERT_TREASURE_II" }, none);
  for (const q of ["Desert Treasure I", "Secrets of the North", "Making Friends with My Arm", "Devious Minds", "The General's Shadow",
    "Curse of the Empty Lord", "Enakhra's Lament", "Temple of the Eye", "The Garden of Death", "Below Ice Mountain", "His Faithful Servants"]) assert.ok(names(r).includes(q), q);
});

test("next step is the first quest you can actually do", () => {
  const r = P.plan(data, { name: "Zulrah", requires: [{ type: "boss", boss: "Zulrah" }] }, { levels: { Agility: 60, Ranged: 50, Crafting: 20 }, done: { PLAGUE_CITY: true } });
  assert.strictEqual(r.next.name, "Biohazard");
});

test("Hiscores: real response for the test account", () => {
  const { account, summary } = A.parse(fs.readFileSync(path.join(__dirname, "fixtures/hiscores_JonzaX.json"), "utf8"), data);
  assert.strictEqual(Object.keys(account.levels).length, 24);
  assert.strictEqual(account.levels.Strength, 98);
  assert.ok(account.done.DRAGON_SLAYER_II, "Vorkath kills prove Dragon Slayer II");
  assert.ok(account.done.REGICIDE === undefined || account.done.REGICIDE);
  const r = P.plan(data, { name: "Vorkath", requires: [{ type: "boss", boss: "Vorkath" }] }, account);
  assert.strictEqual(r.todo.length, 0, "Vorkath already unlocked");
  // Legends' Quest is implied done through Dragon Slayer II
  assert.ok(P.withImpliedDone(data, account).done.LEGENDS_QUEST);
  assert.ok(summary.some((s) => /boss kills/.test(s)));
});

test("Hiscores boss names map onto the Wiki boss table", () => {
  const h = L("tests/fixtures/hiscores_JonzaX.json");
  const start = h.activities.findIndex((a) => a.name === "Abyssal Sire");
  const missing = h.activities.slice(start).map((a) => a.name).filter((n) => !A.bossFor(n, data.bosses));
  assert.deepStrictEqual(missing, []);
  assert.strictEqual(A.bossFor("Theatre of Blood: Hard Mode", data.bosses), "Theatre of Blood");
});

test("WikiSync: format sample (synthetic until a real sync is available)", () => {
  const { account, warnings } = A.parse(fs.readFileSync(path.join(__dirname, "fixtures/wikisync_format_sample.json"), "utf8"), data);
  assert.ok(account.done.BIOHAZARD && account.done.SHIELD_OF_ARRAV && account.done.RECIPE_FOR_DISASTER_DWARF && account.done.ARDOUGNE_EASY);
  assert.ok(account.started.UNDERGROUND_PASS && !account.done.ARDOUGNE_MEDIUM && !account.done.DESERT_TREASURE_II);
  assert.ok(warnings.some((w) => w.includes("Some Future Quest")));
  assert.match(A.parse('{"code":"NO_USER_DATA","error":"No user data found."}', data).warnings[0], /WikiSync plugin/);
});

test("Osmumten's fang: Tombs of Amascut needs Beneath Cursed Sands", () => {
  const r = P.plan(data, { name: "fang", requires: [{ type: "obtain", item: "Osmumten's fang" }] }, none);
  assert.deepStrictEqual(r.kills.map((k) => k.boss), ["Tombs of Amascut"]);
  assert.ok(names(r).includes("Beneath Cursed Sands"));
});

test("item routes come from Wiki recipes and drops", () => {
  const r = P.plan(data, { name: "Ultor ring", requires: [{ type: "obtain", item: "Ultor ring" }] }, none);
  assert.deepStrictEqual(r.kills.map((k) => k.boss).sort(), ["Duke Sucellus", "Vardorvis"]);
  assert.ok(names(r).includes("Desert Treasure II - The Fallen Empire"));
  assert.strictEqual(r.skills.find((s) => s.skill === "Magic").level, 90);
  const bp = P.plan(data, { name: "bp", requires: [{ type: "obtain", item: "Toxic blowpipe (empty)" }] }, none);
  assert.deepStrictEqual(bp.kills.map((k) => k.boss), ["Zulrah"]);
  assert.strictEqual(bp.skills.find((s) => s.skill === "Fletching").level, 78);
});
