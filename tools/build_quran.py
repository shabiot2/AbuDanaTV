"""Fetch the exact Uthmani text of the verses the launcher shows and write it as quran.js.

The text comes from api.alquran.cloud (Tanzil Uthmani text), with api.quran.com as a fallback.
Nothing is typed by hand: every verse is downloaded, so the app shows the mushaf text exactly.
"""
import json
import sys
import time
import urllib.request

VERSES = ["13:28", "94:5-6", "2:152", "2:153", "2:201", "3:139", "11:115", "14:7", "16:128", "20:25-26",
          "25:74", "17:24", "26:80", "33:41-42", "40:60", "50:16", "51:56", "55:13", "93:5", "29:69",
          "2:45", "3:8", "14:40", "18:10", "23:118", "28:24", "12:86", "9:51"]

ADHKAR = ["2:255", "2:285", "2:286"] + [f"112:{i}" for i in range(1, 5)] + [f"113:{i}" for i in range(1, 6)] + [f"114:{i}" for i in range(1, 7)]


def expand(ref):
    s, r = ref.split(":")
    a, _, b = r.partition("-")
    return [f"{s}:{i}" for i in range(int(a), int(b or a) + 1)]


def get(url):
    err = None
    for i in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "AbuDanaTV-build/1.0"})
            with urllib.request.urlopen(req, timeout=30) as r:
                return json.load(r)
        except Exception as e:  # network hiccup: wait and try again
            err = e
            time.sleep(2 + 3 * i)
    raise err


def fetch(key):
    try:
        j = get(f"https://api.alquran.cloud/v1/ayah/{key}/quran-uthmani")
        return j["data"]["text"], "alquran.cloud"
    except Exception:
        j = get(f"https://api.quran.com/api/v4/verses/by_key/{key}?fields=text_uthmani")
        return j["verse"]["text_uthmani"], "quran.com"


def main(out_path):
    keys = []
    for ref in VERSES:
        keys += expand(ref)
    keys += ADHKAR
    keys = list(dict.fromkeys(keys))
    out, basmala = {}, None
    for k in keys:
        text, src = fetch(k)
        text = text.replace("﻿", "").strip()
        s, a = map(int, k.split(":"))
        words = text.split(" ")
        # The first verse of a sura carries the basmala in some editions; keep it apart.
        if a == 1 and s not in (1, 9) and len(words) > 4 and words[0].startswith("بِس"):
            basmala = basmala or " ".join(words[:4])
            text = " ".join(words[4:])
        out[k] = text
        print(f"{k:>7}  {src:<13} {text[:60]}")
    if basmala:
        out["_basmala"] = basmala
    missing = [k for k in keys if not out.get(k)]
    if missing:
        sys.exit(f"missing verses: {missing}")
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("window.QURAN=" + json.dumps(out, ensure_ascii=False) + ";\n")
    print(f"wrote {len(out)} entries to {out_path}")


if __name__ == "__main__":
    main(sys.argv[1])
