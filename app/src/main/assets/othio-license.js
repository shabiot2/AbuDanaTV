/* Othio activation: one code per purchase, tied to one device.
   Set window.OTHIO_LIC = {app:'tv', pub:'<public key, base64 SPKI>', buy:'<shop link>'} before this file.
   While pub is empty nothing is locked. */
(function(){
  const C = Object.assign({app:'app', pub:'', buy:'', online:null}, window.OTHIO_LIC || {});
  const AB = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
  const b32 = u => {let o='',v=0,n=0;for(const x of u){v=(v<<8)|x;n+=8;while(n>=5){o+=AB[(v>>>(n-5))&31];n-=5}}if(n)o+=AB[(v<<(5-n))&31];return o};
  const unb32 = s => {s=s.toUpperCase().replace(/[^0-9A-Z]/g,'').replace(/O/g,'0').replace(/[IL]/g,'1');const o=[];let v=0,n=0;for(const ch of s){const i=AB.indexOf(ch);if(i<0)return null;v=(v<<5)|i;n+=5;if(n>=8){o.push((v>>>(n-8))&255);n-=8}}return new Uint8Array(o)};
  const enc = t => new TextEncoder().encode(t);
  const KEY = 'othio-lic-' + C.app;
  const rawId = () => {
    try { if (window.Android && Android.deviceId) { const d = Android.deviceId(); if (d) return 'a:' + d; } } catch (e) {}
    try { let d = localStorage.getItem('othio-dev'); if (!d) { d = b32(crypto.getRandomValues(new Uint8Array(10))); localStorage.setItem('othio-dev', d); } return 'w:' + d; } catch (e) { return 'w:none'; }
  };
  let device = '', ok = !C.pub, ready;
  async function deviceCode() {
    const h = new Uint8Array(await crypto.subtle.digest('SHA-256', enc(C.app + ':' + rawId())));
    return b32(h.slice(0, 10)).match(/.{4}/g).join('-');
  }
  async function verify(code) {
    if (!C.pub) return true;
    const sig = unb32(code || '');
    if (!sig || sig.length !== 64) return false;
    try {
      const k = await crypto.subtle.importKey('spki', Uint8Array.from(atob(C.pub), c => c.charCodeAt(0)), {name:'ECDSA', namedCurve:'P-256'}, false, ['verify']);
      return await crypto.subtle.verify({name:'ECDSA', hash:'SHA-256'}, k, sig, enc('OTHIO1|' + C.app + '|' + device));
    } catch (e) { return false; }
  }
  ready = (async () => {
    try { device = await deviceCode(); } catch (e) { device = '----'; }
    if (C.pub) { let s = ''; try { s = localStorage.getItem(KEY) || ''; } catch (e) {} ok = await verify(s); }
  })();
  async function activate(code) {
    code = (code || '').trim();
    let good = false;
    if (C.online && /^[0-9a-f-]{30,}$/i.test(code)) { try { good = !!(await C.online(code, device)); } catch (e) {} }
    else good = await verify(code);
    if (good) { ok = true; try { localStorage.setItem(KEY, code); } catch (e) {} }
    return good;
  }
  function lock(done) {
    const d = document.createElement('div');
    d.setAttribute('role', 'dialog');
    d.style.cssText = 'position:fixed;inset:0;z-index:2147483000;display:grid;place-items:center;background:rgba(4,22,20,.82);font-family:inherit;direction:rtl';
    d.innerHTML = '<div style="background:#0d2a26;color:#eafaf6;border:1px solid #1f5a52;border-radius:22px;padding:28px;width:min(520px,92vw);text-align:center;box-shadow:0 20px 60px rgba(0,0,0,.5)">' +
      '<div style="font-size:28px;font-weight:800;color:#3fd1c1;letter-spacing:.06em">OTHIO</div>' +
      '<p style="font-size:20px;margin:12px 0 6px">هذي الميزة تحتاج تفعيل</p>' +
      '<p style="opacity:.8;margin:0 0 14px">رقم جهازك: <b dir="ltr" style="letter-spacing:.08em">' + device + '</b></p>' +
      '<textarea dir="ltr" rows="3" placeholder="الصق كود التفعيل هنا" style="width:100%;font:16px monospace;padding:10px;border-radius:12px;border:1px solid #2b7d72;background:#082220;color:#fff"></textarea>' +
      '<p class="m" style="min-height:1.4em;margin:8px 0;color:#ff9b8a"></p>' +
      '<button class="a" style="font-size:18px;padding:12px 26px;border-radius:14px;border:0;background:#2fc3b3;color:#04201d;font-weight:800">تفعيل</button> ' +
      '<button class="x" style="font-size:18px;padding:12px 22px;border-radius:14px;border:1px solid #2b7d72;background:none;color:#eafaf6">رجوع</button>' +
      (C.buy ? '<p style="margin:16px 0 0;opacity:.85">تشتري الكود من ' + C.buy.replace(/[<>"&]/g, '') + '</p>' : '') +
      '<p style="margin:14px 0 0;font-size:13px;opacity:.6">كل كود يشتغل على جهاز واحد · © Othio</p></div>';
    const close = () => { d.remove(); window.removeEventListener('keydown', esc, true); };
    const esc = e => { if (e.key === 'Escape' || e.key === 'GoBack' || e.keyCode === 4) { e.stopPropagation(); e.preventDefault(); close(); } };
    window.addEventListener('keydown', esc, true);
    d.querySelector('.x').onclick = close;
    d.querySelector('.a').onclick = async () => {
      const m = d.querySelector('.m');
      m.textContent = '...';
      if (await activate(d.querySelector('textarea').value)) { close(); if (done) done(); }
      else m.textContent = 'الكود ما يطابق هذا الجهاز';
    };
    document.body.appendChild(d);
    setTimeout(() => d.querySelector('textarea').focus(), 50);
  }
  /* gate(fn): runs fn when the app is activated, otherwise shows the activation box first */
  function gate(fn) { if (ok) return fn(); ready.then(() => ok ? fn() : lock(fn)); }
  /* Lemon Squeezy licence keys, when the shop is set up: OTHIO_LIC.online = OthioLicense.lemonSqueezy */
  async function lemonSqueezy(key, dev) {
    const r = await fetch('https://api.lemonsqueezy.com/v1/licenses/activate', {method:'POST', headers:{Accept:'application/json'}, body:new URLSearchParams({license_key:key, instance_name:dev})});
    const j = await r.json();
    return !!(j && j.activated);
  }
  window.OthioLicense = {gate, lock, activate, lemonSqueezy, ready, get ok() { return ok; }, get device() { return device; }};
})();
