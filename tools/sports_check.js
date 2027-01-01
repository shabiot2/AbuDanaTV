// Prints the day's matches the way the TV will show them: kooora's table (channels, commentators, Arabic names)
// merged with ESPN's live scores, using the app's own code (app/src/main/assets/sports.js).
// Never fails the build. With --samples it also prints the raw pages (gzip+base64) for checking the screens.
"use strict";
const fs = require("fs"), vm = require("vm"), zlib = require("zlib");

const ctx = {};
vm.createContext(ctx);
vm.runInContext(fs.readFileSync(__dirname + "/../app/src/main/assets/sports.js", "utf8"), ctx);
const S = ctx.SPORTS;
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
const SAMPLES = process.argv.includes("--samples");

async function get(url) {
  for (let i = 0; i < 3; i++) {
    try {
      const r = await fetch(url, { headers: { "User-Agent": UA, "Accept-Language": "ar,en;q=0.8" } });
      const body = await r.text();
      return { status: r.status, body };
    } catch (e) {
      if (i === 2) return { status: 0, body: "", err: String(e) };
      await new Promise(res => setTimeout(res, 2000 * (i + 1)));
    }
  }
}
function sample(name, body) {
  if (!SAMPLES || !body) return;
  const b = zlib.gzipSync(Buffer.from(body, "utf8")).toString("base64"), size = 60000, n = Math.ceil(b.length / size);
  for (let i = 0; i < n; i++) console.log(`SAMPLE ${name} ${i + 1}/${n} ${b.slice(i * size, (i + 1) * size)}`);
}
const hhmm = t => { const m = S.riyadhMinutes(t); return String(Math.floor(m / 60)).padStart(2, "0") + ":" + String(m % 60).padStart(2, "0"); };

async function day(offset) {
  const d = S.dayOf(Date.now(), offset);
  console.log(`\n===== day ${offset >= 0 ? "+" : ""}${offset}: ${d.y}-${d.m + 1}-${d.d} =====`);
  const list = await get(S.LIST_URL);
  console.log("channels page:", list.status, list.body.length, "chars");
  if (offset === 0) sample("list", list.body);
  const link = S.findDayLink(list.body, d);
  console.log("day article:", link || "(not found)");
  let rows = [];
  if (link) {
    const art = await get(link);
    console.log("article:", art.status, art.body.length, "chars");
    sample("day" + offset, art.body);
    rows = S.parseDay(art.body);
    console.log("rows:", rows.length);
    rows.forEach(r => console.log(`  ${r.hm == null ? "--:--" : String(Math.floor(r.hm / 60)).padStart(2, "0") + ":" + String(r.hm % 60).padStart(2, "0")} [${r.slug || "?"}] ${r.comp} | ${r.round} | ${r.home} - ${r.away} | ${r.ch} | ${r.com}`));
  }
  const wanted = S.slugsFor(rows);
  if (link && rows.some(r => !r.comp)) { // a table without its heading: what stands before it
    const html = (await get(link)).body, i = html.search(/<table\b/i);
    console.log("no heading before the first table:", html.slice(Math.max(0, i - 9000), i).replace(/<(script|style|svg)[\s\S]*?<\/\1>/gi, "").replace(/\s(?:class|style|data-[\w-]+|href|src|srcset|id|aria-[\w-]+)="[^"]*"/g, "").replace(/\s+/g, " ").slice(-2200));
  }
  let events = [];
  for (const slug of wanted) {
    const r = await get(S.espnUrl(slug, d.y, d.m, d.d));
    let evs = [];
    try { evs = S.parseEspn(r.body, slug); } catch (e) { /* not JSON */ }
    console.log(`espn ${slug}: ${r.status}, ${evs.length} events`);
    sample(`espn-${slug}-${d.y}${String(d.m + 1).padStart(2, "0")}${String(d.d).padStart(2, "0")}`, r.body);
    events = events.concat(evs);
  }
  const list2 = rows.length ? S.merge(rows, events, d) : S.fromEspn(events, d);
  console.log(`merged: ${list2.length} matches, ${list2.filter(x => x.live).length} with live data`);
  list2.forEach(x => console.log(`  ${x.t ? hhmm(x.t) : "--:--"} ${x.live ? "✓" : "·"} ${x.comp} | ${x.home.ar} ${x.home.score}-${x.away.score} ${x.away.ar} | ${x.state} ${x.detail} | ${x.ch}`));
  if (SAMPLES && offset === 0) { // team logos, as the TV asks for them
    const urls = [...new Set(list2.flatMap(x => [x.home.logo, x.away.logo]).filter(Boolean).map(S.logoUrl))];
    for (const u of urls) {
      try {
        const r = await fetch(u, { headers: { "User-Agent": UA } });
        if (r.ok) console.log("LOGO " + encodeURIComponent(u) + " " + Buffer.from(await r.arrayBuffer()).toString("base64"));
        else console.log("logo", r.status, u);
      } catch (e) { console.log("logo failed", u); }
    }
  }
}

// the teams of the leagues the TV offers to follow, and their logos (only with --samples)
async function teams() {
  if (!SAMPLES) return;
  for (const slug of ["ksa.1", "eng.1", "esp.1", "ita.1", "ger.1", "fra.1"]) {
    const r = await get(`https://site.api.espn.com/apis/site/v2/sports/soccer/${slug}/teams`);
    sample(`teams-${slug}.json`, r.body);
    let T = [];
    try { T = JSON.parse(r.body).sports[0].leagues[0].teams.map(x => x.team || x); } catch (e) { console.log("teams", slug, r.status, "(not read)"); }
    console.log(`teams ${slug}: ${r.status}, ${T.length} teams`);
    for (const t of T) {
      const href = ((t.logos || [])[0] || {}).href || t.logo || "";
      if (!href) continue;
      const u = S.logoUrl(href);
      try {
        const lr = await fetch(u, { headers: { "User-Agent": UA } });
        if (lr.ok) console.log("LOGO " + encodeURIComponent(u) + " " + Buffer.from(await lr.arrayBuffer()).toString("base64"));
        else console.log("logo", lr.status, u);
      } catch (e) { console.log("logo failed", u); }
    }
  }
}

(async () => {
  try {
    await day(0);
    await day(-1);
    await teams();
    // which league codes ESPN knows (an unknown one answers with an error)
    const seen = new Set();
    const all = ["ksa.1", "ksa.kings.cup", "ksa.super_cup", "afc.champions", "afc.cup", "afc.asian.cup", "uefa.champions", "uefa.europa",
      "uefa.europa.conf", "eng.1", "eng.fa", "eng.league_cup", "esp.1", "esp.copa_del_rey", "esp.super_cup", "ita.1", "ita.coppa_italia",
      "ger.1", "ger.dfb_pokal", "fra.1", "fra.coupe_de_france", "tur.1", "por.1", "ned.1", "usa.1", "caf.champions", "caf.confed", "fifa.cwc"];
    for (const slug of all) {
      if (seen.has(slug)) continue;
      seen.add(slug);
      const r = await get(`https://site.api.espn.com/apis/site/v2/sports/soccer/${slug}/scoreboard`);
      let name = "";
      try { const j = JSON.parse(r.body); name = (j.leagues && j.leagues[0] && j.leagues[0].name) || ""; } catch (e) { name = "(not json)"; }
      console.log(`league ${slug}: ${r.status} ${name}`);
    }
  } catch (e) {
    console.log("sports check failed:", e && e.stack || e);
  }
})();
