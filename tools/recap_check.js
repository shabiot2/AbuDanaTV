// The recaps the TV would play for the finished matches of yesterday and today, found with the app's own code
// (app/src/main/assets/sports.js) on the live pages: which video, from whom, and whether it may play embedded.
// Never fails the build. With a file name it also writes the lists there, for tools/device_test.py.
"use strict";
const fs = require("fs"), vm = require("vm"), ctx = {};
vm.createContext(ctx);
vm.runInContext(fs.readFileSync(__dirname + "/../app/src/main/assets/sports.js", "utf8"), ctx);
const S = ctx.SPORTS, OUT = process.argv[2], N = +(process.env.RECAPS || 6);
const H = { "User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36", "Accept-Language": "ar,en;q=0.8" };
const get = async u => { try { const r = await fetch(u, { headers: H }); return { status: r.status, body: await r.text() }; } catch (e) { return { status: 0, body: "" }; } };
const search = async q => { const r = await get("https://www.youtube.com/results?hl=ar&gl=SA&sp=EgQIAxAB&search_query=" + encodeURIComponent(q)); const L = S.parseYt(r.body); console.log(`    «${q}»: ${r.status}, ${r.body.length} chars, ${L.length} videos`); return L; };
(async () => {
  const out = [], list = await get(S.LIST_URL);
  for (const off of [-1, 0]) {
    const d = S.dayOf(Date.now(), off), link = S.findDayLink(list.body, d); if (!link) { console.log("no table for day", off); continue; }
    const rows = S.parseDay((await get(link)).body), slugs = [...new Set(rows.map(r => r.slug).filter(Boolean))]; let ev = [];
    for (const s of slugs) { const r = await get(S.espnUrl(s, d.y, d.m, d.d)); try { ev = ev.concat(S.parseEspn(r.body, s)); } catch (e) { /* not JSON */ } }
    const done = S.merge(rows, ev, d).filter(m => m.state === "post").sort((a, b) => /ثمانية|beIN/.test(b.ch) - /ثمانية|beIN/.test(a.ch));
    console.log(`day ${off}: ${rows.length} matches, ${done.length} finished`);
    for (const m of done.slice(0, N)) {
      console.log(`\n  ${m.home.ar} ${m.home.score}-${m.away.score} ${m.away.ar} | ${m.comp} | ${m.ch}`);
      const all = await search(`ملخص مباراة ${m.home.ar} و${m.away.ar} ${m.comp}`);
      let L = S.rankRecaps(all, m, Date.now());
      if (L.length < 3) { const more = await search(`اهداف ${m.home.ar} ${m.away.ar} ملخص`); L = S.rankRecaps(all.concat(more.filter(v => !all.some(x => x.v === v.v))), m, Date.now()); }
      L = L.slice(0, 9);
      for (const v of L) { const r = await get("https://www.youtube.com/oembed?format=json&url=" + encodeURIComponent("https://www.youtube.com/watch?v=" + v.v)); v.e = r.status === 200 ? 1 : r.status === 401 || r.status === 403 ? 0 : -1; v.st = r.status; }
      const best = L.filter(v => v.e !== -1).sort((a, b) => (b.s + 5 * (b.e === 1)) - (a.s + 5 * (a.e === 1)));
      best.forEach((v, i) => console.log(`   ${i ? " " : "▶"} ${v.e ? "in the app " : "on its page"} ${String(v.s).padStart(3)} ${v.v} ${Math.floor(v.len / 60)}:${String(v.len % 60).padStart(2, "0")} | ${v.t} | ${v.by} | ${v.ago}`));
      if (!best.length) all.slice(0, 5).forEach(v => console.log(`     left out: ${v.t} | ${v.by} | ${v.len}s | ${v.ago}`));
      if (process.env.SHOW_FIRST && all[0]) { const f = all[0], r = await get("https://www.youtube.com/oembed?format=json&url=" + encodeURIComponent("https://www.youtube.com/watch?v=" + f.v)); console.log(`     before this: ${r.status === 200 ? "played" : "left for the YouTube app (" + r.status + ")"} | ${f.t} | ${f.by}`); }
      out.push({ m: `${m.home.ar} ${m.home.score}-${m.away.score} ${m.away.ar}`, L: best.map(v => ({ v: v.v, e: v.e === 1, t: v.t })) });
    }
  }
  if (OUT) fs.writeFileSync(OUT, JSON.stringify(out));
  console.log(`\n${out.filter(x => x.L.length).length} of ${out.length} matches have a recap; ${out.filter(x => x.L[0] && x.L[0].e).length} play embedded, ${out.filter(x => x.L[0] && !x.L[0].e).length} on their YouTube page`);
})().catch(e => console.log("recap check:", e));
