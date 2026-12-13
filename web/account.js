// Turns pasted Hiscores / WikiSync JSON into the planner's account shape.
//   Hiscores: secure.runescape.com/m=hiscore_oldschool/index_lite.json?player=NAME
//     {name, skills:[{name, level, xp, rank}], activities:[{name, score, rank}]}  (score -1 = unranked)
//   WikiSync: sync.runescape.wiki/runelite/player/NAME/STANDARD
//     {username, quests:{"<in-game quest name>": 0|1|2}, levels:{Skill: n},
//      achievement_diaries:{Region:{Tier:{complete, tasks}}}, ...}   (2 = finished, 1 = started)
//   Format of WikiSync taken from the Wiki's own reader, MediaWiki:Gadget-wikisync-core.js.
(function (root) {
  "use strict";
  // Hiscores activity names that differ from the Wiki boss table's names.
  const HISCORE_BOSS = { "The Gauntlet": "Crystalline Hunllef", "The Corrupted Gauntlet": "Corrupted Hunllef", "Barrows Chests": "Ahrim the Blighted",
    "Nightmare": "The Nightmare", "Kree'Arra": "Kree'arra", "Thermonuclear Smoke Devil": "Thermonuclear smoke devil", "Mimic": "The Mimic",
    "Shellbane Gryphon": "Shellbane gryphon", "The Royal Titans": "Royal Titans", "Lunar Chests": "Blood Moon" };

  function emptyAccount() { return { rsn: "", levels: {}, done: {}, started: {}, qp: null, ironman: false, kudos: null, kc: {}, sources: [] }; }

  function questKeyIndex(quests) {
    const idx = {};
    for (const k in quests) { const q = quests[k]; idx[q.name] = k; if (q.gameName) idx[q.gameName] = k; }
    return idx;
  }

  // Quests that a boss kill proves done: the boss's unconditional quest requirements.
  function questsProvenByBoss(boss) {
    return boss ? boss.requires.filter((r) => r.type === "quest" && (r.state || "finished") === "finished").map((r) => r.quest) : [];
  }

  function bossFor(activity, bosses) {
    const n = HISCORE_BOSS[activity] || activity.replace(/: (Challenge|Hard|Expert) Mode$/, "");  // raid modes count as the raid
    if (bosses[n]) return n;
    const lc = n.toLowerCase();
    return Object.keys(bosses).find((b) => b.toLowerCase() === lc || b.toLowerCase() === "the " + lc) || null;
  }

  // Returns {account, summary:[...], warnings:[...]}; never throws on bad input.
  function parse(text, data, base) {
    const acc = JSON.parse(JSON.stringify(base || emptyAccount()));
    const summary = [], warnings = [];
    let j;
    try { j = JSON.parse(text); } catch (e) { return { account: acc, summary, warnings: ["That isn't the copied JSON. Copy the whole page, including the { at the start."] }; }
    if (j && j.code === "NO_USER_DATA") return { account: acc, summary, warnings: ["WikiSync has no data for that name. Install the WikiSync plugin in RuneLite and log in once."] };

    if (Array.isArray(j.skills)) {  // Hiscores
      let n = 0;
      for (const s of j.skills) if (s.name !== "Overall" && s.level > 0) { acc.levels[s.name] = s.level; n++; }
      if (j.name) acc.rsn = j.name;
      summary.push(`${n} skill levels`);
      const inferred = new Set();
      for (const a of j.activities || []) {
        if (!(a.score > 0)) continue;
        const b = bossFor(a.name, data.bosses || {});
        if (b) { acc.kc[b] = a.score; for (const q of questsProvenByBoss(data.bosses[b])) if (!acc.done[q]) { acc.done[q] = true; inferred.add(q); } }
      }
      if (inferred.size) summary.push(`${inferred.size} quests worked out from boss kills (${[...inferred].map((k) => data.quests[k].name).join(", ")}, plus everything they need)`);
      acc.sources.push({ kind: "Hiscores", at: new Date().toISOString() });
    }
    if (j.quests && typeof j.quests === "object" && !Array.isArray(j.quests)) {  // WikiSync
      const idx = questKeyIndex(data.quests);
      let d = 0, s = 0; const unknown = [];
      for (const name in j.quests) {
        const k = idx[name];
        if (!k) { if (j.quests[name] === 2) unknown.push(name); continue; }
        if (j.quests[name] === 2) { acc.done[k] = true; d++; } else if (j.quests[name] === 1) { acc.started[k] = true; s++; }
      }
      if (j.levels) for (const k in j.levels) if (k !== "Overall") acc.levels[k] = j.levels[k];
      for (const region in j.achievement_diaries || {}) {
        for (const tier in j.achievement_diaries[region]) {
          const k = idx[`${region} ${tier} Diary`];
          if (k && j.achievement_diaries[region][tier].complete) { acc.done[k] = true; d++; }
        }
      }
      if (j.username) acc.rsn = j.username;
      summary.push(`${d} completed quests and diaries` + (s ? `, ${s} started` : ""));
      if (unknown.length) warnings.push(`Not in the quest data yet: ${unknown.join(", ")}`);
      acc.sources.push({ kind: "WikiSync", at: new Date().toISOString() });
    }
    if (!summary.length) warnings.push("Couldn't find levels or quests in that text.");
    return { account: acc, summary, warnings };
  }

  const api = { parse, emptyAccount, bossFor, questsProvenByBoss, HISCORE_BOSS };
  if (typeof module !== "undefined" && module.exports) module.exports = api; else root.Account = api;
})(typeof self !== "undefined" ? self : this);
