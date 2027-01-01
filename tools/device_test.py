#!/usr/bin/env python3
"""The app on a real Android (an emulator, over adb): a match's recap plays inside it, whether or not it may be embedded, and
a channel whose first stream is dead goes on to the next one. YouTube asks data centres to sign in, so the machine that builds
the app cannot play its videos: there the same screens are driven on a stand-in for YouTube's page (see Tube below).

    python3 tools/device_test.py OthioTV.apk recaps.json      # needs adb, ffmpeg and: pip install websocket-client pillow
"""
import base64, io, json, os, re, socket, subprocess, sys, tempfile, threading, time, urllib.request
from http.server import BaseHTTPRequestHandler, SimpleHTTPRequestHandler, ThreadingHTTPServer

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


FWD = ['']


def pages():
    pid = adb('shell', 'pidof', APP)
    if not pid.isdigit():
        return []
    if FWD[0] != pid:   # once: setting it again cuts the connections that are open
        adb('forward', 'tcp:9333', 'localabstract:webview_devtools_remote_' + pid)
        FWD[0] = pid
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


HOME = r'android_asset/index'   # index.html, or index_old.html where the TV's browser is older
PROBE = """(function(){var p=document.getElementById('movie_player'),v=document.querySelector('video'),e=document.querySelector('.ytp-error,yt-player-error-message-renderer');
  return JSON.stringify({url:location.href.slice(0,60),player:!!p,t:v?Math.round(v.currentTime*10)/10:null,paused:v?v.paused:null,full:!!document.fullscreenElement,ad:!!(p&&p.classList.contains('ad-showing')),
  err:e&&e.offsetParent?e.innerText.slice(0,160):'',title:document.title.slice(0,80),st:p&&p.getPlayerState?p.getPlayerState():null,
  ok:(function(){try{var r=p.getPlayerResponse().playabilityStatus;return r.status+' '+(r.reason||'')}catch(x){return ''+x}})(),
  rs:v?v.readyState:null,ve:v&&v.error?v.error.code+' '+v.error.message:'',vis:document.visibilityState,foc:document.hasFocus(),said:(p||document.body).innerText.replace(/\\s+/g,' ').slice(0,160)})})()"""


class Tube(threading.Thread):
    """A stand-in for YouTube's video pages: {video id: html}. The emulator is pointed at a proxy that never answers, and
    whatever video page the app opens is answered from here over the WebView's debugging port."""
    def __init__(self, html):
        super().__init__(daemon=True)
        self.html, self.seen, self.on, self.log = html, set(), True, []
        self.mute = socket.socket(); self.mute.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); self.mute.bind(('0.0.0.0', 8098)); self.mute.listen(64)
        adb('shell', 'settings', 'put', 'global', 'http_proxy', '10.0.2.2:8098'); time.sleep(3)
        self.start()

    def run(self):
        while self.on:
            for p in pages():
                v = re.search(r'youtube\.com/watch\?v=([\w-]{11})', p.get('url', ''))
                if v and p['id'] not in self.seen:
                    self.seen.add(p['id'])
                    threading.Thread(target=self.hold, args=(p, v.group(1)), daemon=True).start()
            time.sleep(.3)

    def note(self, *a):
        self.log.append('%.1f %s' % (time.time() % 1000, ' '.join(str(x) for x in a)))

    def hold(self, p, v):
        self.note('page', p['id'][:6], p['url'])
        try:
            ws = websocket.create_connection(p['webSocketDebuggerUrl'], suppress_origin=True, timeout=120)
        except Exception as x:
            print('  stand-in: could not attach to', p['id'], x)
            self.seen.discard(p['id'])
            return
        n = [0]

        def send(m, **a):
            n[0] += 1
            ws.send(json.dumps({'id': n[0], 'method': m, 'params': a}))
        send('Fetch.enable', patterns=[{'urlPattern': '*'}])
        send('Page.navigate', url='https://www.youtube.com/watch?v=' + v)
        try:
            while self.on:
                m = json.loads(ws.recv())
                if m.get('method') != 'Fetch.requestPaused':
                    self.note(p['id'][:6], json.dumps(m)[:160])
                    continue
                r = m['params']
                self.note(p['id'][:6], 'asks for', r['request']['url'][:70])
                if '/watch?v=' + v in r['request']['url'] and v in self.html:
                    send('Fetch.fulfillRequest', requestId=r['requestId'], responseCode=200, responseHeaders=[{'name': 'Content-Type', 'value': 'text/html; charset=utf-8'}],
                         body=base64.b64encode(self.html[v].encode()).decode())
                else:
                    send('Fetch.failRequest', requestId=r['requestId'], errorReason='ConnectionRefused')
        except Exception as x:
            self.note(p['id'][:6], 'over:', x)


def watch_page(video, status='OK', ad=False):
    """The parts of YouTube's watch page the app works with: the player and its functions, its full-screen key and button, an advert with Skip."""
    return """<!doctype html><title>stand-in</title><body style="margin:0;background:#fff;color:#000;font:30px sans-serif">a page around the player
<div id="movie_player" class="%s" style="position:relative;width:640px;height:360px;background:#333"><video style="width:100%%;height:100%%;object-fit:contain"></video>
<button class="ytp-skip-ad-button" style="position:absolute;right:4%%;bottom:22%%;width:15%%;height:9%%;display:%s">Skip</button>
<button class="ytp-fullscreen-button" style="position:absolute;right:0;bottom:0;width:48px;height:48px">F</button></div>
<script>var p=document.getElementById('movie_player'),v=p.querySelector('video'),b=p.querySelectorAll('button'),ST='%s';
v.src=URL.createObjectURL(new Blob([Uint8Array.from(atob('%s'),function(c){return c.charCodeAt(0)})],{type:'video/webm'}));
p.playVideo=function(){if(ST=='OK')v.play()};p.pauseVideo=function(){v.pause()};p.getPlayerState=function(){return v.ended?0:v.paused?2:1};p.getCurrentTime=function(){return v.currentTime};
p.seekTo=function(t){v.currentTime=t};p.getPlayerResponse=function(){return {playabilityStatus:{status:ST}}};
function full(){window.asked=(window.asked||0)+1;if(document.fullscreenElement)document.exitFullscreen();else p.requestFullscreen().then(function(){p.style.width=p.style.height='100%%'},function(e){window.fullErr=''+e})}
document.addEventListener('keydown',function(e){if(e.key=='f')full()});b[1].onclick=full;b[0].onclick=function(){window.skipped=1;b[0].style.display='none';p.classList.remove('ad-showing')};p.playVideo()</script>""" % (
        'ad-showing' if ad else '', 'block' if ad else 'none', status, video)


SEE = """(function(){var v=document.querySelector('video');return JSON.stringify({t:v?Math.round(v.currentTime*10)/10:null,paused:v?v.paused:null,full:!!document.fullscreenElement,asked:window.asked||0,
  err:window.fullErr||'',skipped:window.skipped||0,w:innerWidth,vw:v?Math.round(v.getBoundingClientRect().width):0,id:new URLSearchParams(location.search).get('v')})})()"""


def see():
    r = js(r'youtube\.com/watch', SEE)
    return json.loads(r) if r and r.startswith('{') else {}


def until(what, t=40):
    t0 = time.time()
    while time.time() - t0 < t:
        if what():
            return time.time() - t0
        time.sleep(.7)
    return None


def key(k, wait=1.2):
    adb('shell', 'input', 'keyevent', 'KEYCODE_' + k)
    time.sleep(wait)


CHANNELS = ['##### BEIN SPORTS #####', '|AR| beIN SPORTS NEWS HD', '|AR| beIN SPORTS 1 4K', '|AR| beIN SPORTS 1 FHD', '|AR| beIN SPORTS 1 HD', '|AR| beIN SPORTS 2 FHD', '|AR| beIN SPORTS 2 HD',
            '|AR| beIN SPORTS 3 FHD', '|AR| beIN SPORTS 4 FHD', '|AR| beIN SPORTS 5 FHD', '|AR| beIN SPORTS 6 FHD', '|AR| beIN SPORTS 7 HD', '|AR| beIN SPORTS 8 HD', '|AR| beIN SPORTS MAX 1 FHD', '|AR| beIN SPORTS MAX 2 FHD',
            '|AR| beIN SPORTS MAX 3 HD', '|AR| beIN SPORTS XTRA 1 HD', '|AR| beIN SPORTS EN 1 HD', 'beIN SPORTS 1 FRENCH FHD', 'SSC1 HD', 'SSC2 HD', 'SSC EXTRA 1 HD', 'Thmanyah 1 HD', 'Thmanyah 2 HD', 'Thmanyah 3 HD', 'AR: ON SPORT MAX HD',
            'MBC 1 HD', 'MBC MASR 2', 'AD SPORTS 1 4K', 'AD SPORTS 2 HD', 'DUBAI SPORTS 1 HD', 'ALKASS 1 HD', 'KSA QURAN HD']


def whole():
    """The matches of the day from their live sources, on a subscription of made-up channels: a finished one opens its recap in the app, one still to be played opens its channel."""
    print('\n--- the matches of the day')
    asked = []

    class Q(BaseHTTPRequestHandler):
        def do_GET(self):
            a = (re.search(r'action=(\w+)', self.path) or [None, ''])[1]
            m = re.search(r'/live/demo/demo/(\d+)\.', self.path)
            if m:
                asked.append(CHANNELS[int(m[1]) - 1000])
                self.send_response(302); self.send_header('Location', 'http://10.0.2.2:8099/ok.m3u8'); self.end_headers()
                return
            out = {'user_info': {'auth': 1, 'status': 'Active', 'exp_date': str(int(time.time()) + 86400 * 200), 'max_connections': '1', 'active_cons': '0', 'allowed_output_formats': ['m3u8', 'ts']},
                   'server_info': {'url': '10.0.2.2', 'port': '8097', 'server_protocol': 'http', 'timezone': 'Asia/Riyadh'}} if not a else \
                [{'category_id': '1', 'category_name': 'SPORTS', 'parent_id': 0}] if a == 'get_live_categories' else \
                [{'num': i + 1, 'name': c, 'stream_id': 1000 + i, 'stream_icon': '', 'category_id': '1', 'epg_channel_id': None, 'tv_archive': 0} for i, c in enumerate(CHANNELS)] if a == 'get_live_streams' else []
            b = json.dumps(out).encode()
            self.send_response(200); self.send_header('Content-Type', 'application/json'); self.send_header('Content-Length', str(len(b))); self.end_headers(); self.wfile.write(b)

        def log_message(self, *a):
            pass
    threading.Thread(target=ThreadingHTTPServer(('0.0.0.0', 8097), Q).serve_forever, daemon=True).start()
    js(HOME, "localStorage.setItem('abudana_xt',JSON.stringify({s:'http://10.0.2.2:8097',u:'demo',p:'demo',name:'demo'}));localStorage.setItem('abudana_layout','dw');location.reload()"); time.sleep(12)
    rows = "JSON.stringify([...document.querySelectorAll('#mList .mr')].map(b=>({k:b.dataset.k,ok:b.dataset.ok,t:b.innerText.replace(/\\s+/g,' ')})))"
    shown = "JSON.stringify([...document.querySelectorAll('.ov')].filter(o=>!o.hidden).map(o=>o.id))"
    for _ in range(4):   # the what's-new card
        key('BACK', 1)
    js(HOME, "document.querySelector('#dwRail [data-s=match]').click()")
    until(lambda: len(json.loads(js(HOME, rows) or '[]')) > 0, 45); time.sleep(4)
    R = json.loads(js(HOME, rows) or '[]')
    for r in R:
        print('  ', r)
    shot('matches')
    done = [r for r in R if 'انتهت' in r['t']]
    click = lambda k: js(HOME, "[...document.querySelectorAll('#mList .mr')].find(b=>b.dataset.k===%s).click()" % json.dumps(k))
    if done:
        adb('logcat', '-c')
        click(done[-1]['k']); time.sleep(3); shot('finished-match')
        ok('a finished match opens its page', 'ovMc' in (js(HOME, shown) or ''), js(HOME, shown))
        js(HOME, "document.querySelector('#mcRecap').click()")
        t = until(lambda: 'YouTubeActivity' in front(), 45)
        ok('its recap opens in the app', t is not None, '%.0f s, %s, "%s"' % (t or -1, done[-1]['t'], js(HOME, "document.querySelector('#toast').textContent")))
        time.sleep(3); shot('recap-opening')
        L = json.loads(js(HOME, "localStorage.getItem('abudana_ythi')") or '{}')
        for v in (list(L.values()) or [{'L': []}])[-1]['L']:
            print('    ', v)
        until(lambda: 'MainActivity' in front(), 60)
        ok('and never leaves it', front().startswith(APP + '/'), front())
        print('   ', ' | '.join(l[33:140] for l in adb('logcat', '-d', '-s', 'OthioTV').splitlines()[-6:]))
        if 'YouTubeActivity' in front():
            key('BACK', 2)
        key('BACK', 1.5)
    todo = [r for r in R if r['ok'] == '1']
    if not todo:
        js(HOME, "[...document.querySelectorAll('#mTabs .tab')].find(t=>t.dataset.d==='1').click()"); time.sleep(8)
        todo = [r for r in json.loads(js(HOME, rows) or '[]') if r['ok'] == '1']
    for r in todo[:6]:
        n = len(asked)
        click(r['k'])
        until(lambda: 'PlayerActivity' in front() or 'ovPick' in (js(HOME, shown) or ''), 25); time.sleep(2)
        print('  %s\n      -> %s' % (r['t'], asked[n] if len(asked) > n else 'asks: ' + str(js(HOME, "document.querySelector('#pickT').textContent"))))
        shot('channel-%d' % todo.index(r)); key('BACK', 2)
    if not todo:
        print('   no match with a channel still to be played at this hour')
    for _ in range(3):
        key('BACK', 1)


def screens():
    """A picture of every page, and nothing of it outside the screen or on top of its neighbour."""
    print('\n--- every page')
    rail = lambda s: "document.querySelector('#dwRail [data-s=%s]').click()" % s
    SP = """(function(){var W=innerWidth,bad=[],L=document.querySelectorAll('#dwRail .dw-it,.top .netchip,.top .round,.ov:not([hidden]) .btn,.ov:not([hidden]) .tab,#dwNow .sg');
      function box(e){return e.getBoundingClientRect()} for(var i=0;i<L.length;i++){var r=box(L[i]);if(!r.width||getComputedStyle(L[i]).visibility==='hidden')continue;
      if(r.left<-2&&!L[i].closest('[class*=row],#dwNow,.apps'))bad.push('outside: '+(L[i].id||L[i].innerText.slice(0,20)));
      var n=L[i].nextElementSibling;if(n&&n.matches('.dw-it,.netchip,.round,.btn,.tab,.sg')&&box(n).width){var q=box(n);if(Math.min(r.right,q.right)-Math.max(r.left,q.left)>3&&Math.min(r.bottom,q.bottom)-Math.max(r.top,q.top)>3&&n!==document.activeElement&&L[i]!==document.activeElement)bad.push('over its neighbour: '+(L[i].id||L[i].innerText.slice(0,20)))}}
      return bad.slice(0,6).join(' | ')})()"""
    bad_ = {}
    for n, c, w in (('p-home', '0', 1), ('p-live', rail('live'), 6), ('p-match', rail('match'), 5), ('p-pray', rail('pray'), 2), ('p-food', rail('food'), 4), ('p-apps', rail('apps'), 2), ('p-kids', rail('kids'), 4), ('p-src', rail('src'), 2), ('p-ai', rail('ai'), 2), ('p-set', rail('set'), 2),
                    ('p-wx', "document.querySelector('#dwWx').click()", 3), ('p-cal', "document.querySelector('#tCal').click()", 2), ('p-radio', "document.querySelector('#tRadio').click()", 2), ('p-adk', "document.querySelector('#tAdk').click()", 2)):
        js(HOME, c); time.sleep(w); shot(n)
        b = js(HOME, SP)
        if b:
            bad_[n] = b
        for _ in range(0 if n == 'p-home' else 2):
            key('BACK', .8)
        if 'MainActivity' not in front():
            bad_[n] = (bad_.get(n) or '') + ' left the page: ' + front()
    for _ in range(3):
        key('DPAD_DOWN', .8)
    shot('p-home-down')
    ok('every page in its place', not bad_, bad_)


def stand_in():
    """The app's side of playing a video on its own page: full screen by itself, the remote, an advert, the end, a refusal."""
    d = tempfile.mkdtemp()
    subprocess.run('ffmpeg -loglevel error -y -f lavfi -i testsrc=size=640x360:rate=12 -f lavfi -i sine -t 60 -c:v libvpx -b:v 90k -deadline realtime -c:a libvorbis -b:a 32k %s/v.webm' % d, shell=True)
    video = base64.b64encode(open(d + '/v.webm', 'rb').read()).decode()
    print('\n--- a stand-in for the video page, %d kB' % (len(video) // 1365))
    tube = Tube({'aaaaaaaaaaa': watch_page(video), 'refused_one': watch_page(video, 'UNPLAYABLE'), 'with_advert': watch_page(video, ad=True)})

    def play(*items):
        js(HOME, 'window.Android.playClips(%s,%s,%s)' % (json.dumps(json.dumps(items)), json.dumps('الهلال ٤ - ٠ الرياض'), json.dumps('ملخص المباراة')))
        time.sleep(1)
    ours = lambda: 'YouTubeActivity' in front()
    told = lambda: ' | '.join(l[33:140] for l in adb('logcat', '-d', '-s', 'OthioTV').splitlines()[-3:])
    running = lambda: (lambda x: x.get('full') and not x.get('paused') and (x.get('t') or 0) > 1)(see())

    play({'v': 'aaaaaaaaaaa', 'e': False})
    shot('page-loading')
    t = until(running)
    ok('its own page: plays full screen by itself', t is not None, '%.0f s %s' % (t or -1, see()))
    time.sleep(2); im = shot('page-playing')
    ok('the picture fills the screen', im is not None and len(set(im.resize((16, 9)).getdata())) > 20 and see().get('vw', 0) > .95 * see().get('w', 1e9), see())
    key('DPAD_CENTER'); a = see(); ok('OK pauses', a.get('paused') is True, a)
    key('DPAD_CENTER'); b = see(); ok('OK plays on', b.get('paused') is False, b)
    key('DPAD_RIGHT'); c = see(); ok('right: 10 seconds on', c.get('t', 0) > b.get('t', 99) + 9, (b.get('t'), c.get('t')))
    key('DPAD_LEFT'); e = see(); ok('left: 10 seconds back', e.get('t', 99) < c.get('t', 0) - 6, (c.get('t'), e.get('t')))
    key('BACK', 2); ok('Back returns to the app', 'MainActivity' in front(), front())

    play({'v': 'aaaaaaaaaaa', 'e': False}); until(running); js(r'youtube\.com/watch', "document.querySelector('video').currentTime=55")
    ok('closes by itself at the end', until(lambda: 'MainActivity' in front(), 20) is not None, front())

    play({'v': 'refused_one', 'e': False}, {'v': 'aaaaaaaaaaa', 'e': False})
    t = until(running); ok('a refused video: on to the next one', t is not None and see().get('id') == 'aaaaaaaaaaa', '%.0f s %s' % (t or -1, see())); key('BACK', 2)

    play({'v': 'aaaaaaaaaaa', 'e': True})
    t = until(running, 60); ok('not playable embedded: its own page, in the app', t is not None and ours(), '%.0f s %s' % (t or -1, see())); key('BACK', 2)

    play({'v': 'with_advert', 'e': False}); t = until(running); ok('an advert plays', t is not None, '%.0f s %s %s' % (t or -1, see(), told()))
    if t is None:
        print('\n'.join('    ' + x for x in tube.log[-30:])); print('   ', [(x['id'][:6], x['url']) for x in pages()])
    for i in range(int(os.environ.get('LOOP') or 0)):   # opened again and again, quickly: every time it must play
        key('BACK', .5 if i % 2 else 2); n = len(tube.log); w = ['aaaaaaaaaaa', 'with_advert'][i % 2]; play({'v': w, 'e': i % 3 == 0}); t = until(running, 50); ok('again %d %s' % (i, w), t is not None and see().get('id') == w, '%.0f s' % (t or -1))
        if t is None:
            print('\n'.join('    ' + x for x in tube.log[n:])); print('   ', [(x['id'][:6], x['url']) for x in pages()], front(), told())
    if os.environ.get('LOOP'):
        key('BACK', 2); play({'v': 'with_advert', 'e': False}); until(running)
    time.sleep(2); shot('page-advert')
    key('DPAD_CENTER', 2); a = see(); ok('OK presses Skip on an advert', a.get('skipped') == 1 and a.get('paused') is False, a); key('BACK', 2)

    play({'v': 'refused_one', 'e': False})
    t = until(lambda: 'MainActivity' in front(), 40); time.sleep(1); shot('nothing-plays'); ok('nothing plays: back in the app with a message, nothing else opens', t is not None, '%.0f s %s' % (t or -1, front()))
    # a TV short of memory closes the pages behind the app: the video closes, the app starts its page again and stays up
    def starve():
        for l in adb('shell', 'ps', '-A', '-o', 'PID,NAME').splitlines():
            if 'webview' in l and 'sandboxed_process' in l:
                adb('shell', 'kill', '-9', l.split()[0])
    page_up = lambda: js(HOME, 'typeof window.Android.playClips') == 'function'
    pid = adb('shell', 'pidof', APP); play({'v': 'aaaaaaaaaaa', 'e': False}); until(running); starve()
    t = until(lambda: 'MainActivity' in front() and page_up(), 40); ok('short of memory during a video: back in the app, same run', t is not None and adb('shell', 'pidof', APP) == pid, '%.0f s, %s, %s -> %s' % (t or -1, front(), pid, adb('shell', 'pidof', APP)))
    time.sleep(6); starve(); time.sleep(2)
    t = until(lambda: 'MainActivity' in front() and page_up(), 40); ok('short of memory on the home: the page starts again', t is not None and adb('shell', 'pidof', APP) == pid, '%.0f s, %s' % (t or -1, front())); time.sleep(4); shot('after-memory')
    tube.on = False
    adb('shell', 'settings', 'put', 'global', 'http_proxy', ':0'); adb('shell', 'svc', 'wifi', 'disable'); adb('shell', 'svc', 'data', 'disable'); time.sleep(5)
    play({'v': 'aaaaaaaaaaa', 'e': True}, {'v': 'with_advert', 'e': True})
    t = until(lambda: 'MainActivity' in front(), 40); shot('offline'); ok('no internet: says so within seconds', t is not None and t < 12, '%.0f s %s' % (t or -1, front()))
    adb('shell', 'svc', 'wifi', 'enable'); adb('shell', 'svc', 'data', 'enable'); time.sleep(5)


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
    age = int((re.search(r'Chrome/(\d+)', js(HOME, 'navigator.userAgent') or '') or [0, 0])[1]); page = js(HOME, "location.pathname.split('/').pop()")
    ok('the page for this browser (%d)' % age, page == ('index_old.html' if age < 88 else 'index.html'), page)
    asks = adb('shell', 'dumpsys', 'package', APP)
    ok('asks for no accessibility', 'BIND_ACCESSIBILITY_SERVICE' not in asks and 'AccessibilityService' not in asks)
    R = json.load(open(sys.argv[2])) if len(sys.argv) > 2 and os.path.exists(sys.argv[2]) else []
    js(HOME, 'window.Android.playClips(%s,"",%s)' % (json.dumps(json.dumps([{'v': 'M7lc1UVf-VE', 'e': False}])), json.dumps('ملخص المباراة')))
    said = ''
    for _ in range(12):
        time.sleep(1.5)
        said = json.loads(next((r for r in [js(r'youtube\.com/watch', PROBE)] if r and r.startswith('{')), '{}')).get('ok') or said
        if re.match(r'[A-Z_]+ ', said):
            break
    key('BACK', 2)
    print("YouTube's answer to this machine:", said)
    inapp = next(([x for x in r['L'] if x['e']] for r in R if any(x['e'] for x in r['L'])), None)
    own = next(([x for x in r['L'] if not x['e']] for r in R if any(not x['e'] for x in r['L'])), None)
    if said.startswith('OK'):   # it lets this machine watch
        real(inapp, own)
    # a channel whose first stream is dead: the next one, by itself
    spare()
    whole()
    screens()
    stand_in()
    log = [x for x in adb('logcat', '-d').splitlines() if re.search(r'Process: %s|ANR in %s' % (APP, APP), x)]
    ok('no crash', not log and adb('shell', 'pidof', APP).isdigit(), log[:4])
    print('FAILED: %s' % bad if bad else 'ALL OK')
    sys.exit(1 if bad else 0)


def real(inapp, own):
    clip('embedded', [{'v': x['v'], 'e': True} for x in inapp][:3] if inapp else [{'v': 'M7lc1UVf-VE', 'e': True}], False)
    if own:
        clip('own page', [{'v': own[0]['v'], 'e': False}], True)
        clip('refused then own page', [{'v': own[0]['v'], 'e': True}], True)
    else:
        clip('own page', [{'v': 'M7lc1UVf-VE', 'e': False}], True)


def spare():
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
    key('BACK')


main()
