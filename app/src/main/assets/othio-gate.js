/* تفعيل Othio TV من النت: رقم التلفزيون يتفعّل من لوحة Othio، ويشتغل على هذي الشاشة بس.
   ما دام ملف التفعيلات ما انعمل، ما ينقفل شي. */
(function(){
  const URLS = ['https://cdn.jsdelivr.net/gh/shabiot2/tatweer@tv-access/access.json', 'https://shabiot2.github.io/tatweer/tv/access.json'];
  const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
  let code = '', me = null, okAt = 0, box = null, timer = 0;
  try { okAt = +localStorage.getItem('othio-tv-ok') || 0; } catch (e) {}
  const mkCode = async () => {
    let id = ''; try { if (window.Android && Android.deviceId) id = Android.deviceId() || ''; } catch (e) {}
    if (!id) { try { id = localStorage.getItem('othio-tv-rnd') || ''; if (!id) { id = KIT.code(); localStorage.setItem('othio-tv-rnd', id); } } catch (e) { id = 'none'; } }
    const h = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode('othio-tv|' + id)));
    let s = ''; for (const x of h) { if (x < 250) s += x % 10; if (s.length === 12) break; } return s;
  };
  const get = async u => { const c = new AbortController(), t = setTimeout(() => c.abort(), 8000); try { const r = await fetch(u + '?t=' + Date.now(), {cache: 'no-store', signal: c.signal}); if (r.status === 404) return {none: 1}; if (!r.ok) throw r.status; return {a: await r.json(), now: Date.parse(r.headers.get('Date') || '') || Date.now()}; } finally { clearTimeout(t); } };
  async function check() {
    code = code || await mkCode();
    let g = null; for (const u of URLS) { try { g = await get(u); break; } catch (e) {} }
    if (!g) return {s: 'net'};
    if (g.none) return {s: 'ok'};
    const a = g.a; if (!a.on) return {s: 'off', a};
    me = me || await KIT.device(code);
    const e = a.k && a.k[me.id];
    if (!e || !e.w || (e.x && e.x < KIT.day(g.now))) return {s: e ? 'end' : 'new', a};
    try { await KIT.open(me.k, KIT.un(e.w), me.id + '|' + e.x); return {s: 'ok'}; } catch (x) { return {s: 'new', a}; }
  }
  const close = () => { clearTimeout(timer); if (box) box.remove(); box = null; window.removeEventListener('keydown', back, true); };
  const back = e => { if (e.key === 'Escape' || e.key === 'GoBack' || e.key === 'BrowserBack' || e.keyCode === 4 || e.keyCode === 8) { e.preventDefault(); e.stopPropagation(); close(); } };
  function draw(r, fn) {
    if (!box) {
      box = document.createElement('div'); box.setAttribute('role', 'dialog');
      box.style.cssText = 'position:fixed;inset:0;z-index:2147483000;display:grid;place-items:center;background:rgba(4,22,20,.9);direction:rtl;font-family:inherit';
      document.body.appendChild(box); window.addEventListener('keydown', back, true);
    }
    const p = (r.a && r.a.pay) || {};
    const T = {net: ['التلفزيون يحتاج إنترنت', 'تأكد من الاتصال وحاول مرة ثانية.'], off: ['الميزة متوقفة مؤقتاً', (r.a && r.a.msg) || 'نعود قريباً إن شاء الله.'], new: ['فعّل Othio TV', 'شراء مرة وحدة، ويشتغل على هذي الشاشة بس.'], end: ['التفعيل متوقف', 'تواصل مع صاحب التطبيق.']}[r.s];
    box.innerHTML = '<div style="background:#0d2a26;color:#eafaf6;border:1px solid #1f5a52;border-radius:28px;padding:36px 44px;width:min(760px,90vw);text-align:center">' +
      '<div style="font-size:40px;font-weight:800;color:#3fd1c1;letter-spacing:.1em">OTHIO</div>' +
      '<p style="font-size:34px;font-weight:800;margin:14px 0 6px">' + esc(T[0]) + '</p><p style="font-size:24px;opacity:.85;margin:0 0 18px">' + esc(T[1]) + '</p>' +
      (r.s === 'new' || r.s === 'end' ? (p.price ? '<div style="font-size:32px;font-weight:800;background:#2fc3b3;color:#04201d;border-radius:16px;padding:8px;margin:0 0 16px">' + esc(KIT.ar(p.price)) + '</div>' : '') +
        '<p style="font-size:22px;margin:0">أرسل رقم التلفزيون لصاحب التطبيق' + (p.iban ? ' مع إيصال التحويل' : '') + '</p>' +
        '<div dir="ltr" style="font-size:54px;font-weight:800;letter-spacing:.08em;margin:8px 0 14px">' + KIT.show(code) + '</div>' +
        (p.iban ? '<p style="font-size:20px;opacity:.85;margin:0">' + esc([p.bank, p.name].filter(Boolean).join('، ')) + '<br><span dir="ltr">' + esc(p.iban) + '</span></p>' : '') +
        (p.wa ? '<p style="font-size:20px;opacity:.85;margin:6px 0 0">واتساب: <span dir="ltr">' + esc(KIT.clean(p.wa)) + '</span></p>' : '') +
        '<p style="font-size:18px;opacity:.7;margin:14px 0 0">تفتح لحالها بعد التفعيل بدقيقة تقريباً.</p>' : '') +
      '<button id="ogb" style="font-size:24px;padding:12px 30px;margin-top:18px;border-radius:16px;border:0;background:#2fc3b3;color:#04201d;font-weight:800">رجوع</button></div>';
    const b = box.querySelector('#ogb'); b.onclick = close; b.focus();
    clearTimeout(timer); timer = setTimeout(async () => { const r2 = await check(); if (!box) return; if (r2.s === 'ok') { done(); close(); fn(); } else draw(r2, fn); }, 25000);
  }
  const done = () => { okAt = Date.now(); try { localStorage.setItem('othio-tv-ok', String(okAt)); } catch (e) {} };
  /* gate(fn): يشغّل الميزة إذا التلفزيون مفعّل، وإلا يطلع رقم التلفزيون وطريقة التفعيل */
  async function gate(fn) {
    if (Date.now() - okAt < 6e5) return fn();
    const r = await check();
    if (r.s === 'ok' || (r.s === 'net' && Date.now() - okAt < 36e5)) { if (r.s === 'ok') done(); return fn(); }
    draw(r, fn);
  }
  window.OthioGate = {gate, check, get code() { return code; }};
})();
