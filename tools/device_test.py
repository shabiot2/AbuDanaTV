#!/usr/bin/env python3
"""The app on a real Android (an emulator, over adb): a match's recap plays inside it, whether or not it may be embedded, and
a channel whose first stream is dead goes on to the next one.

    python3 tools/device_test.py OthioTV.apk recaps.json      # needs adb, ffmpeg and: pip install websocket-client pillow
"""
import base64, io, json, os, re, subprocess, sys, threading, time, urllib.request
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

import websocket
from PIL import Image

APP = 'com.abudana.tv'
bad = []


def adb(*a, raw=False, t=120):
    r = subprocess.run(['adb', *a], capture_output=True, timeout=t)
    return r.stdout if raw else (r.stdout + r.stderr).decode('utf-8', 'replace').strip()


def ok(name, c, more=''):
    print(('OK   ' if c else 'FAIL ') + name, str(more)[:400], flush=True)
    if not c:
        bad.append(name)


def shot(name):
    try:
        im = Image.open(io.BytesIO(adb('exec-out', 'screencap', '-p', raw=True))).convert('RGB')
    except Exception as e:
        print('no shot', name, e)
        return None
    b = io.BytesIO()
    im.resize((960, 540)).save(b, 'JPEG', quality=55)
    t = base64.b64encode(b.getvalue()).decode()
    print('SHOT-BEGIN %s' % name)
    for i in range(0, len(t), 4000):
        print('SHOT ' + t[i:i + 4000])
    print('SHOT-END', flush=True)
    return im


def pages():
    pid = adb('shell', 'pidof', APP)
    if not pid.isdigit():
        return []
    adb('forward', 'tcp:9333', 'localabstract:webview_devtools_remote_' + pid)
    try:
        return json.load(urllib.request.urlopen('http://127.0.0.1:9333/json', timeout=5))
    except Exception:
        return []


def js(match, e):
    for p in pages():
        if re.search(match, p.get('url', '')):
            try:
                ws = websocket.create_connection(p['webSocketDebuggerUrl'], suppress_origin=True, timeout=30)
                ws.send(json.dumps({'id': 1, 'method': 'Runtime.evaluate', 'params': {'expression': e, 'returnByValue': True}}))
                while True:
                    m = json.loads(ws.recv())
                    if m.get('id') == 1:
                        ws.close()
                        r = m.get('result', {})
                        return r.get('result', {}).get('value') if 'exceptionDetails' not in r else 'ERR ' + json.dumps(r['exceptionDetails'])[:300]
            except Exception as x:
                return 'ERR %s' % x
    return None


def front():
    m = re.search(r'(?:mResumedActivity|topResumedActivity|ResumedActivity)[^\n]*?([\w.]+/[\w.$]+)', adb('shell', 'dumpsys', 'activity', 'activities'))
    return m.group(1) if m else ''


def settle():
    for _ in range(10):
        adb('shell', 'rm', '-f', '/sdcard/ui.xml')
        adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
        x = adb('exec-out', 'cat', '/sdcard/ui.xml')
        m = re.search(r'text="[^"]*responding[^"]*"', x)
        if not m:
            return
        b = re.search(r'text="(?:Wait|Close app)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
        if b:
            a, c, d, e = map(int, b.groups())
            adb('shell', 'input', 'tap', str((a + d) // 2), str((c + e) // 2))
        time.sleep(5)


HOME = r'index\.html'
PROBE = """(function(){var p=document.getElementById('movie_player'),v=document.querySelector('video'),e=document.querySelector('.ytp-error,yt-player-error-message-renderer');
  return JSON.stringify({url:location.href.slice(0,60),player:!!p,t:v?Math.round(v.currentTime*10)/10:null,paused:v?v.paused:null,full:!!document.fullscreenElement,ad:!!(p&&p.classList.contains('ad-showing')),
  err:e&&e.offsetParent?e.innerText.slice(0,160):'',title:document.title.slice(0,80),st:p&&p.getPlayerState?p.getPlayerState():null,
  ok:(function(){try{var r=p.getPlayerResponse().playabilityStatus;return r.status+' '+(r.reason||'')}catch(x){return ''+x}})(),
  rs:v?v.readyState:null,ve:v&&v.error?v.error.code+' '+v.error.message:'',vis:document.visibilityState,foc:document.hasFocus(),said:(p||document.body).innerText.replace(/\\s+/g,' ').slice(0,160)})})()"""


def clip(name, items, page):
    print('\n---', name, items)
    js(HOME, 'window.Android.playClips(%s,%s,%s)' % (json.dumps(json.dumps(items)), json.dumps('الهلال ٤ - ٠ الرياض'), json.dumps('ملخص المباراة')))
    time.sleep(3)
    ok(name + ': the player is ours', 'YouTubeActivity' in front(), front())
    t0, seen, first = time.time(), None, None
    while time.time() - t0 < (75 if page else 40):
        r = js(r'youtube\.com/watch' if page else r'com\.abudana\.tv/player', PROBE if page else "JSON.stringify({s:document.getElementById('poster').className,tm:document.getElementById('tm').textContent,k:document.getElementById('k').textContent,t:document.getElementById('t').textContent})")
        if r != seen:
            print('  %4.1fs %s' % (time.time() - t0, r), flush=True)
            seen = r
        d = json.loads(r) if r and r.startswith('{') else {}
        if (d.get('full') and not d.get('paused') and (d.get('t') or 0) > 2) if page else (d.get('s') == 'off'):
            first = time.time() - t0
            break
        if 'YouTubeActivity' not in front():
            break
        time.sleep(1.5)
    shot(name.replace(' ', '-'))
    ok(name + ': plays inside the app', first is not None, 'after %.0f s' % first if first else seen)
    if first is not None and page:
        time.sleep(3)
        shot(name.replace(' ', '-') + '-3s')
        adb('shell', 'input', 'keyevent', 'KEYCODE_DPAD_CENTER'); time.sleep(1.5)
        a = json.loads(js(r'youtube\.com/watch', PROBE) or '{}')
        ok(name + ': OK pauses', a.get('paused') is True or a.get('ad'), a)
        adb('shell', 'input', 'keyevent', 'KEYCODE_DPAD_CENTER'); time.sleep(1.5)
        adb('shell', 'input', 'keyevent', 'KEYCODE_DPAD_RIGHT'); time.sleep(2)
        b = json.loads(js(r'youtube\.com/watch', PROBE) or '{}')
        ok(name + ': right skips on', b.get('ad') or (b.get('t') or 0) > (a.get('t') or 0) + 8, (a.get('t'), b.get('t')))
    for l in adb('logcat', '-d', '-s', 'OthioTV').splitlines()[-4:]:
        print('  log', l[:200])
    f = front()
    ok(name + ': never left the app', f.startswith(APP + '/'), f)
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')
    time.sleep(2)
    ok(name + ': Back returns to the app', 'MainActivity' in front(), front())


def main():
    print('Android', adb('shell', 'getprop', 'ro.build.version.release'))
    adb('root'); adb('wait-for-device')
    adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
    adb('shell', 'settings', 'put', 'secure', 'immersive_mode_confirmations', 'confirmed')   # a tablet's "viewing full screen" box; TVs have none
    print('WebView', re.findall(r'Current WebView package[^\n]*', adb('shell', 'dumpsys', 'webviewupdate')))
    adb('shell', 'wm', 'size', '1920x1080'); adb('shell', 'wm', 'density', '320')
    time.sleep(10); settle()
    ok('installs', 'Success' in adb('install', '-r', sys.argv[1], t=300))
    adb('logcat', '-c')
    adb('shell', 'monkey', '-p', APP, '-c', 'android.intent.category.LEANBACK_LAUNCHER', '1')
    time.sleep(12); settle()
    if APP not in front():
        adb('shell', 'am', 'start', '-n', APP + '/.MainActivity'); time.sleep(12)
    for _ in range(20):
        if js(HOME, 'typeof window.Android.playClips') == 'function':
            break
        time.sleep(2)
    ok('the page is up', js(HOME, 'typeof window.Android.playClips') == 'function', [p.get('url') for p in pages()])
    shot('home')
    R = json.load(open(sys.argv[2])) if len(sys.argv) > 2 and os.path.exists(sys.argv[2]) else []
    inapp = next(([x for x in r['L'] if x['e']] for r in R if any(x['e'] for x in r['L'])), None)
    own = next(([x for x in r['L'] if not x['e']] for r in R if any(not x['e'] for x in r['L'])), None)
    clip('embedded', [{'v': x['v'], 'e': True} for x in inapp][:3] if inapp else [{'v': 'M7lc1UVf-VE', 'e': True}], False)
    if own:
        clip('own page', [{'v': own[0]['v'], 'e': False}], True)
        clip('refused then own page', [{'v': own[0]['v'], 'e': True}], True)
    else:
        clip('own page', [{'v': 'M7lc1UVf-VE', 'e': False}], True)
    # a channel whose first stream is dead: the next one, by itself
    os.makedirs('/tmp/hls', exist_ok=True); os.chdir('/tmp/hls')
    subprocess.run('ffmpeg -loglevel error -y -f lavfi -i testsrc=size=640x360:rate=25 -f lavfi -i sine -t 60 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -f hls -hls_time 4 -hls_list_size 0 ok.m3u8', shell=True)
    asked, when = [], []

    class Q(SimpleHTTPRequestHandler):
        def log_message(self, *a):
            asked.append(self.path); when.append(time.time())
    threading.Thread(target=ThreadingHTTPServer(('0.0.0.0', 8099), Q).serve_forever, daemon=True).start()
    js(HOME, 'window.Android.playList(%s,0,true)' % json.dumps(json.dumps([{'t': 'beIN SPORTS 1', 'u': 'http://10.0.2.2:8099/dead.m3u8', 'l': '', 'a': ['http://10.0.2.2:8099/dead2.m3u8', 'http://10.0.2.2:8099/ok.m3u8']}])))
    t0 = time.time()
    while time.time() - t0 < 40 and not any(x.endswith('.ts') and 'ok' in x for x in asked):
        time.sleep(1)
    time.sleep(3); im = shot('spare-stream')
    k = next((i for i, x in enumerate(asked) if 'ok' in x and x.endswith('.ts')), None)
    ok('two dead streams, then the one that works, in under 12 s', k is not None and when[k] - when[0] < 12, ('%.1f s ' % (when[k] - when[0]) if k is not None else '') + ' '.join(asked[:20]))
    ok('and shows a picture', im is not None and len(set(im.resize((16, 9)).getdata())) > 20 and 'PlayerActivity' in front(), front())
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK'); time.sleep(1)
    log = [x for x in adb('logcat', '-d').splitlines() if re.search(r'FATAL EXCEPTION|Process: %s' % APP, x)]
    ok('no crash', not log and adb('shell', 'pidof', APP).isdigit(), log[:4])
    print('FAILED: %s' % bad if bad else 'ALL OK')
    sys.exit(1 if bad else 0)


main()
