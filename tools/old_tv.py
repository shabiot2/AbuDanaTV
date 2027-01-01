#!/usr/bin/env python3
"""index_old.html: the TV page in the CSS an older TV browser knows.

An Android 11 TV comes with a WebView from 2020 (Chromium 83), and some never update it. That browser runs the page's
script but not all of its style sheet: no "inset", no ":is()", no "gap" between the items of a flex row, and so on, so the
screen falls apart. The build makes this copy from index.html and MainActivity opens it when the TV's WebView is older
than 88. Every other TV gets index.html itself, which this never changes.

    python3 tools/old_tv.py app/src/main/assets/index.html app/src/main/assets/index_old.html
"""
import itertools
import re
import sys

# rows whose spacing is set in a rule that does not say how they are laid out: what they are
KNOWN = {'.mrow .mt.sum': 'col', '#ovPick .m-top': 'row', '.it.ch': 'col', '.st-now': 'row', '.shelf': 'col', '.sh-pr .wp-top': 'row', '.sh-pr .w-verse': 'row', '.sh-m': 'row',
         '.sgrow': 'row', '.tv-live': 'col', '#wxTry': 'row', '.sc2.box': 'row', '.sc2.tk': 'row', '.pray-l .d': 'col', '.wz-lv': 'row', '.rd-lv': 'row', '.wd': 'col', '.xt-saved .btn': 'row', '.dw-mt.sm': 'grid',
         '.dw-mt.xs': 'grid', 'body.dw .dw-now .sg-x': 'grid', 'body.dw .dw-now .sg-art.match': 'row', 'body.dw .dw-now .sg-art.match .sc2': 'row', 'body.dw .apps': 'row',
         'body.dw .panel .rec-top': 'row', 'body.dw .it.ch': 'col', 'body.dw .rec-col ul': 'grid', 'body.dw .rec-col ol': 'grid', 'body.dw .rec-desc': 'grid', '.hub-g.six': 'row',
         '.kd-end': 'col', '.kdp .row-g': 'wrap', '.rec-col.wide ul': 'grid'}
TAIL = {'.actions': 'row', '.dock': 'row', '.brand': 'row', '.st-now': 'row', '.st-wx': 'row', '.shelf': 'col'}   # by the end of the selector, in any look
SHOWN = ':not([hidden])'


# ---------- reading the style sheet ----------

def parse(s):
    """[('rule', selector, body) | ('at', prelude, [children]) | ('raw', text)], in order"""
    out, i, n = [], 0, len(s)

    def until(i, stops):
        d = 0
        while i < n:
            c = s[i]
            if c in '"\'':
                j = i + 1
                while s[j] != c:
                    j += 2 if s[j] == '\\' else 1
                i = j + 1
                continue
            if s.startswith('/*', i):
                i = s.index('*/', i) + 2
                continue
            if c == '(':
                d += 1
            elif c == ')':
                d -= 1
            elif d <= 0 and c in stops:
                return i
            i += 1
        return n
    while i < n:
        j = until(i, '{;}')
        if j >= n:
            break
        pre = re.sub(r'/\*.*?\*/', '', s[i:j], flags=re.S).strip()
        if s[j] == ';':
            out.append(('raw', pre + ';'))
            i = j + 1
            continue
        k, d = j + 1, 1
        while d:
            k = until(k, '{}')
            d += 1 if s[k] == '{' else -1
            k += 1
        body = s[j + 1:k - 1]
        if re.match(r'@(media|supports)\b', pre):
            out.append(('at', pre, parse(body)))
        elif pre.startswith('@'):
            out.append(('raw', pre + '{' + re.sub(r'/\*.*?\*/', '', body, flags=re.S) + '}'))
        else:
            out.append(('rule', pre, body))
        i = k
    return out


def split(s, sep=','):
    """at the top level only"""
    out, cur, d, q = [], '', 0, ''
    for c in s:
        if q:
            cur += c
            q = '' if c == q else q
            continue
        if c in '"\'':
            q = c
        elif c in '([':
            d += 1
        elif c in ')]':
            d -= 1
        if c == sep and d == 0:
            out.append(cur.strip())
            cur = ''
        else:
            cur += c
    return [x for x in out + [cur.strip()] if x]


def decls(body):
    out = []
    for d in split(re.sub(r'/\*.*?\*/', '', body, flags=re.S), ';'):
        if ':' in d:
            p, v = d.split(':', 1)
            out.append((p.strip(), v.strip()))
    return out


# ---------- the older words ----------

def plain(sel):
    """a selector without :is(): every combination written out"""
    m = re.search(r':(?:is|where)\(', sel)
    if not m:
        return [sel]
    i, d = m.end(), 1
    while d:
        d += {'(': 1, ')': -1}.get(sel[i], 0)
        i += 1
    return list(itertools.chain.from_iterable(plain(sel[:m.start()] + x + sel[i:]) for x in split(sel[m.end():i - 1])))


def box(v):
    """top right bottom left, from one to four values"""
    imp = ' !important' if '!important' in v else ''
    x = split(v.replace('!important', '').strip(), ' ')
    return [y + imp for y in (x * 4 if len(x) == 1 else x * 2 if len(x) == 2 else x + [x[1]] if len(x) == 3 else x)][:4]


def older(p, v):
    if p == 'inset':
        return list(zip(('top', 'right', 'bottom', 'left'), box(v)))
    m = re.match(r'(margin|padding)-(inline|block)$', p)
    if m:
        a = box(v)
        side = ('inline-start', 'inline-end') if m[2] == 'inline' else ('top', 'bottom')
        return [(m[1] + '-' + side[0], a[0]), (m[1] + '-' + side[1], a[1])]
    if p.startswith('margin') and re.search(r'\bauto\b', v) and '!important' not in v:   # "push to the far side" wins over the row's spacing
        return [(p, v + ' !important')]
    return [(p, re.sub(r'color-mix\(in srgb,\s*(var\([^)]*\))[^)]*\)', r'\1', v))]


def gaps(D):
    """(between rows, between columns) of a rule that sets them, else None"""
    g = D.get('gap')
    if g is None and 'row-gap' not in D and 'column-gap' not in D:
        return None
    x = split((g or '0').replace('!important', ''), ' ')
    return D.get('row-gap', x[0]), D.get('column-gap', x[-1])


def kind(sel, D):
    """row, col, wrap, grid, or None when the rule has no spacing"""
    if 'grid' in D.get('display', ''):
        return 'grid'
    if 'flex' in D.get('display', ''):
        return 'col' if 'column' in D.get('flex-direction', '') + D.get('flex-flow', '') else \
            'wrap' if re.search(r'(?<!no)wrap', D.get('flex-wrap', '') + ' ' + D.get('flex-flow', '')) else 'row'
    k = KNOWN.get(sel) or next((v for t, v in TAIL.items() if re.search(re.escape(t) + r'$', sel)), None)
    if not k:
        sys.exit('old_tv.py: how is "%s" laid out? It sets a gap; add it to KNOWN (row, col, wrap or grid).' % sel)
    return k


def spaced(sel, k, row, col):
    """the spacing as margins. Bare text beside an element gets it from the element (.tA text after it, .tB text before it: the script below)"""
    if k == 'col':
        return ['%s>%s~%s{margin-top:%s}' % (sel, SHOWN, SHOWN, row), '%s>.tA{margin-bottom:%s}' % (sel, row), '%s>.tB{margin-top:%s}' % (sel, row)]
    if k == 'wrap':
        return ['%s{margin-inline-start:calc(-1*%s);margin-bottom:calc(-1*%s)}' % (sel, col, row), '%s>%s{margin-inline-start:%s;margin-bottom:%s}' % (sel, SHOWN, col, row)]
    return ['%s>%s~%s{margin-inline-start:%s}' % (sel, SHOWN, SHOWN, col), '%s>.tA{margin-inline-end:%s}' % (sel, col), '%s>.tB{margin-inline-start:%s}' % (sel, col)]


ROWS = []


def write(nodes):
    out = []
    for x in nodes:
        if x[0] == 'raw':
            out.append(x[1])
        elif x[0] == 'at':
            out.append(x[1] + '{' + write(x[2]) + '}')
        else:
            sels = list(itertools.chain.from_iterable(plain(s) for s in split(x[1])))
            ds = decls(x[2])
            D = dict(ds)
            g = gaps(D)
            groups = {}   # the same rule for rows and grids, apart
            for s in sels:
                groups.setdefault(kind(s, D) if g else None, []).append(s)
            for k, ss in groups.items():
                keep = [y for p, v in ds if not (k in ('row', 'col', 'wrap') and p in ('gap', 'row-gap', 'column-gap')) for y in older(p, v)]
                if keep:
                    out.append(','.join(ss) + '{' + ';'.join(p + ':' + v for p, v in keep) + '}')
                if k in ('row', 'col', 'wrap'):
                    for s in ss:
                        out += spaced(s, k, *g)
                        ROWS.append(re.split(r'[\s>+~]+', s)[-1].split('::')[0])
    return '\n'.join(out)


SCRIPT = '''<script>/* an older TV browser: the spacing beside bare text goes on the element next to it */
(function(){var F=%s;
function real(n){return n.nodeType===1||n.nodeType===3&&/\\S/.test(n.data)}
function side(n,k){do n=n[k];while(n&&!real(n));return n&&n.nodeType===1?n:null}
function one(e){for(var n=e.firstChild;n;n=n.nextSibling)if(n.nodeType===3&&real(n)){var a=side(n,"previousSibling"),b=side(n,"nextSibling");if(a)a.classList.add("tA");if(b)b.classList.add("tB")}}
function all(e){if(e.matches(F))one(e);var L=e.querySelectorAll(F);for(var i=0;i<L.length;i++)one(L[i])}
new MutationObserver(function(R){for(var i=0;i<R.length;i++){var m=R[i],t=m.target;if(!m.addedNodes.length)continue;if(t.nodeType===1&&t.matches(F))one(t);
for(var j=0;j<m.addedNodes.length;j++)if(m.addedNodes[j].nodeType===1)all(m.addedNodes[j])}}).observe(document.documentElement,{childList:true,subtree:true});
/* and it forgets scroll-margin (the heading above, the strip below) when the item sits in a row that scrolls sideways */
var P=Element.prototype,go=P.scrollIntoView;P.scrollIntoView=function(o){go.call(this,o);
var c=getComputedStyle(this),t=parseFloat(c.scrollMarginTop)||0,b=parseFloat(c.scrollMarginBottom)||0;if(t||b)for(var p=this.parentElement;p;p=p.parentElement){
if(!/auto|scroll/.test(getComputedStyle(p).overflowY)||p.scrollHeight<=p.clientHeight+1)continue;
var r=this.getBoundingClientRect(),q=p.getBoundingClientRect(),k=q.height/p.offsetHeight||1,up=q.top-r.top+t*k,dn=r.bottom+b*k-q.bottom;
if(up>0)p.scrollTop-=up/k;else if(dn>0)p.scrollTop+=Math.min(dn,-up)/k;return}}})();</script>
'''


def main(src, dst):
    import json
    s = open(src, encoding='utf-8').read()
    fix = open(re.sub(r'[^/]*$', '', __file__) + 'old_tv.css', encoding='utf-8').read()
    s, n = re.subn(r'(<style[^>]*>)(.*?)(</style>)', lambda m: m[1] + '\n' + write(parse(m[2])) + '\n' + m[3], s, flags=re.S)
    assert n == 1, 'one style sheet expected, found %d' % n
    script = SCRIPT % json.dumps(','.join(dict.fromkeys(ROWS)))
    s = s.replace('</style>', '/* by hand, tools/old_tv.css */\n' + fix + '</style>\n' + script, 1)
    open(dst, 'w', encoding='utf-8').write(s)
    print('%s: %d kB, %d spaced rows' % (dst, len(s.encode()) // 1024, len(ROWS)))


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
