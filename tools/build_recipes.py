"""Collect the recipe videos the launcher shows and write them as recipes_seed.js.

1. The latest videos of the cooking channels (their public YouTube feeds; long videos first).
2. A how-to video for each built-in recipe of the page (the top YouTube result for "طريقة عمل <dish>").

The app refreshes (1) by itself and can look up (2) on its own; this copy is what it shows on first
run or with no internet. The build never fails here: with no network it writes empty lists.

usage: build_recipes.py <out recipes_seed.js> <index.html>
       build_recipes.py --stills-to-log <recipes_seed.js>   (video stills as base64 lines, for checking the screens)
"""
import base64
import json
import re
import sys
import time
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

SOURCES = [("UCMM7pqZRzJIWk-YZiH5eKIg", "منال العالم"), ("UCccDaIZNgWu8HLKK8kCZTTw", "أطيب طبخة")]
NS = {"a": "http://www.w3.org/2005/Atom", "yt": "http://www.youtube.com/xml/schemas/2015",
      "m": "http://search.yahoo.com/mrss/"}
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
RENDERER = re.compile(r'videoRenderer(?:\\x22|")\s*:\s*(?:\{|\\x7b)\s*(?:\\x22|")videoId(?:\\x22|")\s*:\s*(?:\\x22|")([\w-]{11})')
TITLE = re.compile(r'"title"\s*:\s*\{\s*"runs"\s*:\s*\[\s*\{\s*"text"\s*:\s*"((?:[^"\\]|\\.)*)"')
# newer result layout
LOCKUP = re.compile(r'"contentId"\s*:\s*"([\w-]{11})"\s*,\s*"contentType"\s*:\s*"LOCKUP_CONTENT_TYPE_VIDEO"')
LOCKUP_TITLE = re.compile(r'"title"\s*:\s*\{\s*"content"\s*:\s*"((?:[^"\\]|\\.)*)"')


def get(url, tries=3):
    err = None
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept-Language": "ar,en;q=0.8"})
            with urllib.request.urlopen(req, timeout=30) as r:
                return r.read()
        except Exception as e:  # network hiccup: wait and try again
            err = e
            time.sleep(2 + 3 * i)
    raise err


def parse_feed(xml, name):
    out = []
    for e in ET.fromstring(xml).findall("a:entry", NS):
        links = " ".join(l.get("href", "") for l in e.findall("a:link", NS))
        out.append({"v": (e.findtext("yt:videoId", "", NS) or "").strip(),
                    "t": (e.findtext("a:title", "", NS) or "").strip(),
                    "d": (e.findtext("m:group/m:description", "", NS) or "").strip()[:3000],
                    "p": (e.findtext("a:published", "", NS) or "").strip(),
                    "c": name, "sh": "/shorts/" in links})
    return [x for x in out if re.fullmatch(r"[\w-]{11}", x["v"])]


def channel(cid, name):
    for q in (f"playlist_id=UULF{cid[2:]}", f"channel_id={cid}"):
        try:
            items = parse_feed(get("https://www.youtube.com/feeds/videos.xml?" + q), name)
            print(f"{name}: {q} -> {len(items)} videos")
            if items:
                return items
        except Exception as e:
            print(f"{name}: {q} failed: {e}")
    return []


def norm(t):
    t = re.sub(r"[ً-ْـ]", "", t)
    return t.replace("أ", "ا").replace("إ", "ا").replace("آ", "ا").replace("ة", "ه").replace("ى", "ي")


def search(dish):
    """Top 4-20 minute video for "how to make <dish>", preferring one whose title names the dish."""
    url = "https://www.youtube.com/results?" + urllib.parse.urlencode(
        {"search_query": "طريقة عمل " + dish, "sp": "EgQQARgD", "hl": "ar", "gl": "SA"})
    html = get(url, tries=2).decode("utf-8", "replace")
    found = []
    for rx, trx in ((RENDERER, TITLE), (LOCKUP, LOCKUP_TITLE)):
        for m in rx.finditer(html):
            t = trx.search(html, m.end(), m.end() + 6000)
            title = json.loads('"' + t.group(1) + '"') if t else ""
            found.append((m.group(1), title))
            if len(found) >= 6:
                break
        if found:
            break
    if not found:
        return None, ""
    key = norm(dish.split()[0])
    for vid, title in found:
        if key in norm(title):
            return vid, title
    return found[0]


def main(out_path, page_path):
    items = []
    for cid, name in SOURCES:
        items += channel(cid, name)
    items.sort(key=lambda x: x["p"], reverse=True)
    for x in items:
        print("  ", x["p"][:10], "short" if x["sh"] else "long ", x["c"], "|", x["t"][:80], "| desc", len(x["d"]))
    longs = [x for x in items if not x["sh"]]
    for x in longs[:2]:  # what a description looks like, to keep the parser honest
        print("---- description of", x["v"], "----\n" + x["d"][:900] + "\n----")

    page = open(page_path, encoding="utf-8").read()
    dishes = list(dict.fromkeys(re.findall(r'\{n:"([^"]+)",tm:', page)))
    cls = {}
    for d in dishes:
        try:
            vid, title = search(d)
            print("  dish", d, "->", vid, "|", title[:80])
            if vid:
                cls[d] = vid
        except Exception as e:
            print("  dish", d, "search failed:", e)
        time.sleep(1.2)

    seed = {"at": int(time.time()), "items": items, "cls": cls}
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("window.RECIPES_SEED=" + json.dumps(seed, ensure_ascii=False) + ";\n")
    print(f"wrote {out_path}: {len(items)} channel videos, {len(cls)}/{len(dishes)} built-in recipes with a video")


def stills_to_log(seed_path):
    """Small video stills printed as base64 lines (STILL <id> <data>), to check the screens with real pictures."""
    text = open(seed_path, encoding="utf-8").read()
    seed = json.loads(text[text.index("=") + 1:].strip().rstrip(";"))
    ids = list(dict.fromkeys([x["v"] for x in seed.get("items", [])] + list(seed.get("cls", {}).values())))
    for v in ids:
        try:
            print("STILL", v, base64.b64encode(get(f"https://i.ytimg.com/vi/{v}/mqdefault.jpg", tries=2)).decode())
        except Exception as e:
            print("still", v, "failed:", e)


if __name__ == "__main__":
    if sys.argv[1] == "--stills-to-log":
        stills_to_log(sys.argv[2])
    else:
        main(sys.argv[1], sys.argv[2])
