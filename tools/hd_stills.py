"""Real HD stills for checking the screens: the Makkah live stream's current frame (found the same way the app
finds it) and the recipe videos named in the commit message as [hdstills:ID,ID]. Printed to the log in base64."""
import base64, os, re, urllib.request

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"


def get(u):
    req = urllib.request.Request(u, headers={"User-Agent": UA, "Accept-Language": "ar,en;q=0.8"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return r.read()


def emit(name, data):
    b = base64.b64encode(data).decode()
    n = (len(b) + 59999) // 60000
    for i in range(n):
        print(f"HDSTILL {name} {i + 1}/{n} {b[i * 60000:(i + 1) * 60000]}")


m = re.search(r"\[hdstills:([\w,-]+)\]", os.environ.get("MSG", ""))
for v in [x for x in (m.group(1).split(",") if m else []) if re.fullmatch(r"[\w-]{11}", x)]:
    for size in ("maxresdefault", "sddefault"):
        try:
            d = get(f"https://i.ytimg.com/vi/{v}/{size}.jpg")
            if len(d) > 5000:
                print("still", v, size, len(d)); emit(v, d); break
        except Exception as e:
            print("miss", v, size, e)
try:
    h = get("https://www.youtube.com/channel/UCos52azQNBgW63_9uDJoPDA/live").decode("utf-8", "replace")
    mm = (re.search(r'<link rel="canonical" href="https://www\.youtube\.com/watch\?v=([\w-]{11})"', h)
          or re.search(r'"videoId":"([\w-]{11})"', h))
    print("haram live id:", mm.group(1) if mm else None, "page", len(h))
    canon = re.search(r'<link rel="canonical" href="([^"]+)"', h)
    title = re.search(r'<meta name="title" content="([^"]*)"', h) or re.search(r"<title>([^<]*)</title>", h)
    owner = re.search(r'"ownerChannelName":"([^"]*)"', h) or re.search(r'<link itemprop="name" content="([^"]*)"', h)
    print("live page | canonical:", canon and canon.group(1), "| title:", title and title.group(1),
          "| channel:", owner and owner.group(1), "| live:", '"isLiveContent":true' in h)
    if mm:
        d = get(f"https://i.ytimg.com/vi/{mm.group(1)}/maxresdefault_live.jpg")
        print("haram still", len(d)); emit("HARAMLIVE01", d)
except Exception as e:
    print("haram miss", e)
