#!/usr/bin/env python3
"""Route cases for the in-app test, from REAL records of the package's places.jsonl only (OSM named objects). Nothing is invented:
a case whose settlement is not found by its exact name is reported as MISSING, not replaced.
Usage: make_app_routes.py places.jsonl out_routes.json
Output: {"routes":[{id, kind, expect:"route"|"failure", from_ll:[lon,lat], to_ll:[lon,lat], from_name, to_name}], "stress":{"repeat":N}, "missing":[...]}"""
import json, random, sys

places = [json.loads(l) for l in open(sys.argv[1], encoding="utf-8") if l.strip()]
def settle(name, cats=("place:city", "place:town")):
    c = [p for p in places if p["name"] == name and p["category"] in cats]
    return c[0] if c else None

NAMES = {"bushehr": "بوشهر", "borazjan": "برازجان", "dalaki": "دالکی", "kangan": "بندر کنگان", "asaluyeh": "عسلویه", "ganaveh": "بندر گناوه",
         "jam": "جم", "dayyer": "بندر دیر", "khormoj": "خورموج", "ahram": "اَهرَم"}
S = {k: settle(v) for k, v in NAMES.items()}
missing = [f"{k} ({NAMES[k]})" for k, v in S.items() if v is None]
def ll(p): return [p["longitude"], p["latitude"]]
routes = []
def add(id_, kind, expect, a, b, an, bn):
    routes.append({"id": id_, "kind": kind, "expect": expect, "from_ll": a, "to_ll": b, "from_name": an, "to_name": bn})

pairs = [("bushehr", "borazjan"), ("borazjan", "bushehr"), ("bushehr", "dalaki"), ("dalaki", "borazjan"), ("borazjan", "dalaki"),
         ("bushehr", "ganaveh"), ("bushehr", "kangan"), ("kangan", "asaluyeh"), ("bushehr", "asaluyeh"), ("bushehr", "khormoj"),
         ("borazjan", "ahram"), ("jam", "asaluyeh"), ("bushehr", "dayyer")]
for a, b in pairs:
    if S[a] and S[b]:
        add(f"intercity-{a}-{b}", "intercity", "route", ll(S[a]), ll(S[b]), S[a]["name"], S[b]["name"])

# inside Bushehr city: named amenities/shops within the city box, fixed seed
rnd = random.Random(20261219)
cityq = [p for p in places if 50.80 <= p["longitude"] <= 50.90 and 28.90 <= p["latitude"] <= 28.99
         and p["category"].split(":")[0] in ("amenity", "shop", "leisure", "aeroway", "tourism", "office") and p["name"]]
rnd.shuffle(cityq)
for i in range(0, min(len(cityq) - 1, 40), 2):
    a, b = cityq[i], cityq[i + 1]
    if abs(a["latitude"] - b["latitude"]) + abs(a["longitude"] - b["longitude"]) < 0.004: continue
    add(f"city-{i // 2:02d}", "city", "route", ll(a), ll(b), a["name"], b["name"])

# Borazjan and Dalaki: local routes between named places within 6 km of the town centre, and villages around them
for key in ("borazjan", "dalaki"):
    c = S[key]
    if not c: continue
    near = [p for p in places if p["category"].split(":")[0] in ("amenity", "shop", "office", "place") and p["name"] and p is not c
            and abs(p["latitude"] - c["latitude"]) < 0.05 and abs(p["longitude"] - c["longitude"]) < 0.05]
    rnd.shuffle(near)
    for i in range(0, min(len(near) - 1, 8), 2):
        add(f"local-{key}-{i // 2}", f"local-{key}", "route", ll(near[i]), ll(near[i + 1]), near[i]["name"], near[i + 1]["name"])
    vill = [p for p in places if p["category"] == "place:village" and abs(p["latitude"] - c["latitude"]) < 0.3 and abs(p["longitude"] - c["longitude"]) < 0.3]
    rnd.shuffle(vill)
    for i, v in enumerate(vill[:3]):
        add(f"village-{key}-{i}", f"village-{key}", "route", ll(v), ll(c), v["name"], c["name"])

# no-answer / invalid cases. Coordinates are plain geography, not map features:
b = S["bushehr"]
if b:
    add("fail-open-sea", "no-road", "failure", [50.0, 27.9], ll(b), "دریا، خارج از شبکه", b["name"])
    add("fail-outside-province", "no-road", "failure", [51.39, 35.69], ll(b), "تهران (خارج از استان)", b["name"])
    add("fail-dest-sea", "no-road", "failure", ll(b), [50.0, 27.9], b["name"], "دریا، خارج از شبکه")
    add("fail-same-point", "same-point", "any", ll(b), ll(b), b["name"], b["name"])
    add("fail-invalid-lat", "invalid", "failure", [50.8, 95.0], ll(b), "عرض جغرافیایی نامعتبر", b["name"])
    add("fail-invalid-lon", "invalid", "failure", [200.0, 28.9], ll(b), "طول جغرافیایی نامعتبر", b["name"])
json.dump({"routes": routes, "stress": {"repeat": 100}, "missing": missing}, open(sys.argv[2], "w"), ensure_ascii=False, indent=1)
from collections import Counter
print("cases", len(routes), dict(Counter(r["kind"] for r in routes)), "MISSING:", missing)
