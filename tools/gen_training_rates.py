#!/usr/bin/env python3
"""Write data/training_rates.json: XP an hour for each skill, by XP bracket, for normal and ironman accounts.
Source: Wise Old Man's "efficient hours played" (EHP) rates (github.com/wise-old-man/wise-old-man, MIT licence).
These are the fastest known methods, so real play is usually slower; the plugin says so."""
import datetime, json, os, re, urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASE = "https://raw.githubusercontent.com/wise-old-man/wise-old-man/master/server/src/api/modules/efficiency/configs/ehp/"
FILES = {"main": "main.ehp.ts", "ironman": "ironman.ehp.ts"}

def parse(ts):
    out = {}
    for block in re.split(r"\n  \{\n\s*skill:", ts)[1:]:
        skill = re.match(r"\s*Skill\.(\w+)", block).group(1).capitalize()
        skill = {"Runecrafting": "Runecraft"}.get(skill, skill)
        methods = block.split("bonuses:")[0]
        rates = []
        for m in re.finditer(r"startExp:\s*([\d_]+),\s*rate:\s*([\d_]+),\s*description:\s*(['\"])(.*?)\3", methods, re.S):
            rates.append({"startExp": int(m.group(1).replace("_", "")), "rate": int(m.group(2).replace("_", "")), "method": m.group(4)})
        out[skill] = rates
    return out

def main():
    data = {}
    for kind, f in FILES.items():
        req = urllib.request.Request(BASE + f, headers={"User-Agent": "adventure-log data generator (github.com/JonzaUK/adventure-log)"})
        with urllib.request.urlopen(req, timeout=30) as r:
            data[kind] = parse(r.read().decode("utf-8"))
    out = {"generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "source": {"name": "Wise Old Man efficient hours played (EHP) rates", "url": "https://github.com/wise-old-man/wise-old-man",
                      "licence": "MIT, Copyright (c) 2020 Ruben Amendoeira"},
           "rates": data}
    json.dump(out, open(os.path.join(ROOT, "data", "training_rates.json"), "w"), indent=0, ensure_ascii=False)
    print("wrote data/training_rates.json:", {k: len(v) for k, v in data.items()})

if __name__ == "__main__":
    main()
