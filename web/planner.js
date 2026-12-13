// Route planner over the generated requirement graph (data/quests.json).
// Pure functions, no DOM: used by the web page and by tools/test_planner.js.
(function (root) {
  "use strict";
  const SKILLS = ["Attack", "Strength", "Defence", "Ranged", "Prayer", "Magic", "Runecraft", "Construction", "Hitpoints", "Agility",
    "Herblore", "Thieving", "Crafting", "Fletching", "Slayer", "Hunter", "Mining", "Smithing", "Fishing", "Cooking", "Firemaking",
    "Woodcutting", "Farming", "Sailing"];

  // Skills that can't be trained at all before a quest. Quest Helper lists these only where a quest
  // says so itself, so the planner adds them whenever a level above the starting level is needed.
  // Hand-kept: the only two such rules in the game (OSRS Wiki: Herblore, Runecraft).
  const SKILL_UNLOCKS = { Herblore: { quest: "DRUIDIC_RITUAL", above: 3 }, Runecraft: { quest: "RUNE_MYSTERIES", above: 1 } };

  function combatLevel(lv) {
    const g = (k, d) => lv[k] || d;
    const base = 0.25 * (g("Defence", 1) + g("Hitpoints", 10) + Math.floor(g("Prayer", 1) / 2));
    const melee = 0.325 * (g("Attack", 1) + g("Strength", 1));
    const range = 0.325 * Math.floor(1.5 * g("Ranged", 1));
    const mage = 0.325 * Math.floor(1.5 * g("Magic", 1));
    return Math.floor(base + Math.max(melee, range, mage));
  }

  // Account: {levels:{Skill:n}, done:{KEY:true}, started:{KEY:true}, qp:number|null, ironman:bool, kudos:number|null}
  function questPoints(data, acc) {
    if (acc.qp != null) return { value: acc.qp, estimated: false };
    let v = 0;
    for (const k in acc.done) { const q = data.quests[k]; if (q && !q.hidden && q.qpReward) v += q.qpReward; }
    return { value: v, estimated: true };
  }

  // Everything a done quest needed must also be done: mark it so.
  function withImpliedDone(data, acc) {
    const done = Object.assign({}, acc.done);
    const visit = (k) => {
      const q = data.quests[k]; if (!q) return;
      (function walk(rs) {
        for (const r of rs) {
          if (r.type === "quest" && (r.state || "finished") === "finished" && !done[r.quest]) { done[r.quest] = true; visit(r.quest); }
          if (r.type === "all") walk(r.of);
        }
      })(q.requires);
    };
    for (const k of Object.keys(done)) visit(k);
    for (const k in data.quests) { const v = data.quests[k].variants; if (v && v.some((x) => done[x])) done[k] = true; }
    return Object.assign({}, acc, { done });
  }

  function plan(data, goal, account) {
    const acc = withImpliedDone(data, account);
    const lv = acc.levels || {};
    const Q = data.quests;
    const order = [];            // quests, prerequisites first
    const seen = new Map();      // key -> entry in order
    const skills = {};           // skill -> {level, why:[], boostable}
    const others = [], choices = [];
    const B = data.bosses || {}, I = data.items || {}, PR = data.prices || {};
    const kills = [], steps = [];   // bosses to kill; item steps (make / drop / buy), materials first
    const killSeen = new Set(), itemSeen = new Set();
    let qpNeed = 0, qpWhy = null, cbNeed = 0, cbWhy = null, kudosNeed = 0;

    const needSkill = (s, level, why, boostable) => {
      const cur = skills[s];
      if (!cur || level > cur.level) skills[s] = { level, why: [why], boostable: !!boostable };
      else if (level === cur.level) { if (!cur.why.includes(why)) cur.why.push(why); cur.boostable = cur.boostable && !!boostable; }
    };
    const has = (r) => {  // is a single requirement already met?
      switch (r.type) {
        case "quest": return !!(acc.done[r.quest] || (r.state && r.state !== "finished" && acc.started && acc.started[r.quest]));
        case "skill": return (lv[r.skill] || (r.skill === "Hitpoints" ? 10 : 1)) >= r.level;
        case "skillsum": return r.skills.reduce((a, s) => a + (lv[s] || 1), 0) >= r.level;
        case "qp": return questPoints(data, acc).value >= r.amount;
        case "combat": return combatLevel(lv) >= r.level;
        case "ironman": return !!acc.ironman === r.is;
        case "kudos": return acc.kudos != null && acc.kudos >= r.amount;
        case "any": return r.of.some(has);
        case "all": return r.of.every(has);
        default: return false;
      }
    };
    // cost of an option, to choose inside "any": already met < skill/quest we can plan < free-text
    const cost = (r) => has(r) ? 0 : r.type === "ironman" ? 99 : r.type === "other" || r.type === "item" ? 50 :
      r.type === "skill" ? Math.max(0, r.level - (lv[r.skill] || 1)) : r.type === "quest" ? 20 : 30;

    function addReqs(reqs, why) {
      for (const r of reqs) {
        switch (r.type) {
          case "quest": addQuest(r.quest, r.state && r.state !== "finished" ? "start" : "finish"); break;
          case "skill": needSkill(r.skill, r.level, why, r.boostable); break;
          case "skillsum": others.push({ text: `${r.level} combined ${r.skills.join(" + ")}`, why, met: has(r) }); break;
          case "qp": if (r.amount > qpNeed) { qpNeed = r.amount; qpWhy = why; } break;
          case "combat": if (r.soft) { others.push({ text: `Combat level ${r.level} (Slayer masters can be asked to ignore this)`, why, met: has(r), blocking: false }); break; }
            if (r.level > cbNeed) { cbNeed = r.level; cbWhy = why; } break;
          case "kudos": kudosNeed = Math.max(kudosNeed, r.amount); others.push({ text: `${r.amount} Kudos (Varrock Museum)`, why, met: has(r) }); break;
          case "all": addReqs(r.of, why); break;
          case "any": {
            if (has(r)) break;
            const best = r.of.slice().sort((a, b) => cost(a) - cost(b))[0];
            choices.push({ text: r.text || describeAny(r, Q), why });
            if (best) addReqs([best], why);
            break;
          }
          case "ironman": break;
          case "combat": break;
          case "boss": addBoss(r.boss, why); break;
          case "obtain": obtain(r.item, why, r.qty || 1, 0); break;
          case "task": others.push({ text: r.text, why, met: false, kind: "task" }); break;
          case "other": case "item": others.push({ text: r.text, why, met: false, blocking: r.blocking !== false, firstTimeOnly: !!r.firstTimeOnly }); break;
          default: others.push({ text: "Unrecognised requirement in source data", why, met: false });
        }
      }
    }
    function addBoss(name, why) {
      if (killSeen.has(name)) return; killSeen.add(name);
      const b = B[name]; if (!b) { others.push({ text: `Unknown boss ${name}`, why, met: false }); return; }
      addReqs(b.requires, name);
      kills.push({ boss: name, why });
    }
    // How to get an item yourself: materials that drop from a boss come from the boss; other
    // tradeable materials are bought; the goal itself and untradeable parts are made. Boss drops you could also buy carry their GE price so the page can offer both.
    function obtain(name, why, qty, depth) {
      const it = I[name], price = PR[name] ? PR[name].price : null;
      if (itemSeen.has(name) || depth > 4) return; itemSeen.add(name);
      const dropsFromBoss = it && it.drops.length;
      if (depth > 0 && !dropsFromBoss && price != null) {  // tradeable material: buy it
        steps.push({ item: name, how: "buy", qty, price, why, canMake: !!(it && it.recipes.length) });
      } else if (it && it.recipes.length && !(depth > 0 && dropsFromBoss)) {
        const r = it.recipes[0];
        for (const m of r.materials) obtain(m.item, name, m.qty, depth + 1);
        for (const s of r.skills) needSkill(s.skill, s.level, name, s.boostable);
        steps.push({ item: name, how: "make", qty, materials: r.materials, tools: r.tools, facility: r.facility, price, why });
      } else if (it && it.drops.length) {
        const unmet = (b) => B[b] ? B[b].requires.filter((x) => !has(x)).length : 99;
        const boss = it.drops.slice().sort((a, b) => unmet(a) - unmet(b))[0];
        addBoss(boss, name);
        steps.push({ item: name, how: "drop", from: boss, alsoFrom: it.drops.filter((b) => b !== boss), qty, price, why });
      } else {
        steps.push({ item: name, how: price != null ? "buy" : "obtain", qty, price, why });
      }
    }
    function addQuest(key, mode) {
      const q = Q[key]; if (!q) { others.push({ text: `Unknown quest ${key}`, why: goal.name, met: false }); return; }
      const done = !!acc.done[key];
      if (seen.has(key)) { const e = seen.get(key); if (mode === "finish") e.mode = "finish"; return; }
      const entry = { key, name: q.name, done, mode, qpReward: q.qpReward || 0 };
      seen.set(key, entry);
      if (!done) addReqs(q.requires, q.name);  // a done quest's own requirements no longer matter
      order.push(entry);
    }

    addReqs(goal.requires || [], goal.name);
    if (goal.quest) addQuest(goal.quest, "finish");
    for (const s in SKILL_UNLOCKS) {
      const u = SKILL_UNLOCKS[s];
      if (skills[s] && skills[s].level > u.above && !acc.done[u.quest] && Q[u.quest]) {
        if (!seen.has(u.quest)) { const e = { key: u.quest, name: Q[u.quest].name, done: false, mode: "finish", qpReward: Q[u.quest].qpReward || 0, unlocks: s }; seen.set(u.quest, e); order.unshift(e); }
      }
    }

    const qp = questPoints(data, acc);
    const skillList = Object.keys(skills).sort((a, b) => SKILLS.indexOf(a) - SKILLS.indexOf(b)).map((s) => {
      const have = lv[s] == null ? null : lv[s];
      return Object.assign({ skill: s, have, met: have != null && have >= skills[s].level, unknown: have == null }, skills[s]);
    });
    // per-quest readiness, and the first quest you can do right now
    for (const e of order) {
      if (e.done) continue;
      const q = Q[e.key];
      e.missing = q.requires.filter((r) => !has(r) && !(r.type === "quest" && seen.get(r.quest) && seen.get(r.quest).done)).map((r) => describe(r, Q));
      e.ready = e.missing.length === 0;
    }
    const next = order.find((e) => !e.done && e.ready) || null;
    return {
      goal: goal.name, quests: order, todo: order.filter((e) => !e.done), next, skills: skillList,
      qp: qpNeed ? { need: qpNeed, why: qpWhy, have: qp.value, estimated: qp.estimated, met: qp.value >= qpNeed } : null,
      combat: cbNeed ? { need: cbNeed, why: cbWhy, have: combatLevel(lv), met: combatLevel(lv) >= cbNeed } : null,
      others, choices, kills, steps,
      cost: steps.filter((s) => s.how === "buy" && s.price).reduce((a, s) => a + s.price * s.qty, 0),
    };
  }

  function describe(r, Q) {
    switch (r.type) {
      case "quest": return (r.state && r.state !== "finished" ? "Start " : "") + (Q[r.quest] ? Q[r.quest].name : r.quest);
      case "skill": return `${r.level} ${r.skill}${r.boostable ? " (boostable)" : ""}`;
      case "skillsum": return `${r.level} combined ${r.skills.join(" + ")}`;
      case "qp": return `${r.amount} quest points`;
      case "combat": return `Combat level ${r.level}`;
      case "kudos": return `${r.amount} Kudos`;
      case "any": return r.text || describeAny(r, Q);
      case "all": return r.of.map((x) => describe(x, Q)).join(" and ");
      case "ironman": return r.is ? "Ironman" : "Not an Ironman";
      case "boss": return `Kill ${r.boss}`;
      case "obtain": return `Get ${r.item}`;
      default: return r.text || "?";
    }
  }
  function describeAny(r, Q) { return "One of: " + r.of.filter((x) => x.type !== "ironman").map((x) => describe(x, Q)).join(" / "); }

  const api = { plan, combatLevel, questPoints, describe, withImpliedDone, SKILLS };
  if (typeof module !== "undefined" && module.exports) module.exports = api; else root.Planner = api;
})(typeof self !== "undefined" ? self : this);
