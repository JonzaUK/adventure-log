#!/usr/bin/env python3
"""Write data/shop_rewards.json: untradeable gear you earn at a minigame or activity and buy with its
points or tokens (Void, Graceful, Castle Wars, Soul Wars, Mahogany Homes and so on), from the OSRS Wiki's
shop data (the storeline bucket).

Kept: equipment (the item has a bonuses infobox) that can't be traded, sold for something other than coins.
Left out: Leagues and speedrunning shops, whose points don't exist on a normal account. Rewards the Wiki
only describes in prose (Barbarian Assault's Commander Connad, the Rogues' Den crate) aren't covered."""
import datetime, json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import wiki

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
NOT_EARNED = {"Coins", "None", "League Points", "Speedrun Points"}


def main():
    rows = wiki.bucket_all(lambda l, o: "bucket('storeline').select('page_name','sold_by','sold_item','store_sell_price','store_currency')"
                           ".limit(%d).offset(%d).run()" % (l, o))
    tradeable = {m["name"] for m in wiki.prices("mapping")}
    candidates = {}
    for r in rows:
        item, cur = (r.get("sold_item") or "").strip(), (r.get("store_currency") or "").strip()
        if not item or "#" in item or cur in NOT_EARNED or item in tradeable or "league" in (r.get("sold_by") or "").lower():
            continue
        try:
            cost = int(float(str(r.get("store_sell_price") or "").replace(",", "")))
        except ValueError:
            continue
        if cost <= 0:
            continue
        old = candidates.get(item)
        if old is None or cost < old["cost"]:
            candidates[item] = {"cost": cost, "currency": cur, "shop": r.get("sold_by") or r.get("page_name")}
    # equipment only
    names = sorted(candidates)
    wearable = set()
    for i in range(0, len(names), 40):
        cond = ",".join("{'page_name','%s'}" % n.replace("'", "\\'") for n in names[i:i + 40])
        for b in wiki.bucket(f"bucket('infobox_bonuses').select('page_name').where(bucket.Or({cond})).limit(500).run()"):
            wearable.add(b["page_name"])
    out_items = {n: candidates[n] for n in names if n in wearable}
    out = {"generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "source": {"name": "OSRS Wiki shop data (storeline bucket)", "url": "https://oldschool.runescape.wiki/",
                      "licence": "CC BY-NC-SA 3.0"},
           "items": out_items}
    json.dump(out, open(os.path.join(ROOT, "data", "shop_rewards.json"), "w"), indent=0, ensure_ascii=False)
    shops = sorted({v["shop"] for v in out_items.values()})
    print("wrote data/shop_rewards.json:", len(out_items), "items from", len(shops), "shops:", ", ".join(shops))


if __name__ == "__main__":
    main()
