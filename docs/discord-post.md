# Draft: question for the RuneLite Discord (#plugin-hub or #development)

Post this before submitting, to check the two features that may be against the
Plugin Hub's rules. Edit freely: it's written in your voice.

---

Hi! I'm working on a Plugin Hub plugin called **Adventure Log** and wanted to check
two parts of it before I submit it.

**What it is:** a goal planner. You pick a goal (a quest, boss, item, unlock, quest
cape, diary cape or Combat Achievement tier) and it shows the steps to get there,
in order: which quests to do, which skills to train and how far, quest points, and
so on, checked against your own account. It reads quest states, levels, varbits and
your bank from the client. It doesn't do quest steps (that's Quest Helper's job), it
makes no network requests, and there's no automation: no menu entries, no input,
nothing clicks for you. It just shows information in a side panel and an optional
"next step" overlay.

**The two things I'm unsure about:**

1. **Boss gear and DPS.** There's a tab where you pick a boss and see suggested gear
   (from your bank, on a budget, or best in slot), a DPS estimate and the expected
   time per kill. I've seen "new high-end PvM boss plugins" on the rejected-features
   list. Does a gear and DPS *planner* count, given that it shows nothing during the
   fight itself? If not, I'll leave the tab out of the Hub version.

2. **A separate window.** Besides the normal sidebar panel, there's an "Open in
   window" button that opens a larger, resizable JFrame with the same content. It
   doesn't touch RuneLite's own frame or sidebar. Is a separate window like that OK?

Source: https://github.com/JonzaUK/adventure-log (branch `claude/planner-and-plugin`)

Thanks!
