# Plugin Hub checklist

Checked against the Plugin Hub's README (github.com/runelite/plugin-hub) and Jagex's third-party
client guidelines.

| Rule | Status |
|---|---|
| Made from the example-plugin template; `runelite-plugin.properties` filled in | Done |
| BSD 2-Clause `LICENSE`; third-party code and data credited in `NOTICE` | Done (Quest Helper, Shortest Path: BSD; OSRS Wiki data: CC BY-NC-SA 3.0) |
| No third-party dependencies (each would need the Hub maintainers to verify it) | Done: only RuneLite's own client |
| Java 11 | Done: `options.release.set(11)` |
| No reflection, threads, processes or file writes of its own | Done: settings and the bank go through `ConfigManager` (per account) |
| Network only through RuneLite's injected `OkHttpClient`, and only when the player asks | Done: the one call (sending gear to the Wiki DPS calculator) is off by default, behind a warning |
| No automation, no menu changes, no input | Done: a planner only; "Show path" hands a point to the Shortest Path plugin through `PluginMessage` |
| No debug output | Done |
| `icon.png` at most 48×72 | Done (48×48) |
| Plugin jar size | About 0.5 MB, including the generated data |
| Tested in the real client | **Not yet**: needs a run on a real account (`./gradlew run`) |

## Submitting

1. Test in the game on a real account, and fix what that turns up.
2. Fork github.com/runelite/plugin-hub and add a file `plugins/adventure-log` containing:

   ```
   repository=https://github.com/JonzaUK/adventure-log.git
   commit=<full hash of the commit to publish>
   ```

3. Open a pull request there. The Hub builds the plugin from that commit and a maintainer reviews it.
