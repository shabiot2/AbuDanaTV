/* Matches of the day for أبو دانة TV: who plays, the live score, and the channel showing each match in Saudi Arabia.

   kooora.com publishes a daily table in Arabic ("جدول مباريات اليوم"): match, Saudi kick-off time, channel and
   commentator, under a heading per competition. ESPN's public scoreboards give the live score, minute and logos.
   This file only finds, parses and merges; the page does the fetching (through the app, so no CORS), and the
   build runs the same code against the live sites as a check (tools/sports_check.js). */
(function (root) {
  "use strict";

  const KOOORA = "https://www.kooora.com";
  const LIST_URL = KOOORA + "/tv-guide-and-streaming/1g5ur1rolvxsy10zop276pqcmi";
  const MONTHS = ["يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"];
  const RIYADH = 180; // UTC+3 all year
  // one calendar day per request (ESPN refuses date ranges for football)
  const espnUrl = (slug, y, m, d) => `https://site.api.espn.com/apis/site/v2/sports/soccer/${slug}/scoreboard?dates=${ymd(y, m, d)}`;
  // ESPN's logos are 500 px; its resizer serves them small
  const logoUrl = u => {
    const m = /^https?:\/\/a\.espncdn\.com(\/i\/teamlogos\/[\w/.-]+\.png)$/i.exec(String(u || ""));
    return m ? `https://a.espncdn.com/combiner/i?img=${m[1]}&w=80&h=80` : (/^https?:\/\//.test(String(u || "")) ? u : "");
  };

  /* ---- text helpers ---- */
  // Arabic spellings and URL forms folded together: hamza seats, taa marbuta, alif maqsura, harakat, tatweel
  function fold(s) {
    return String(s || "").normalize("NFC").replace(/[ًٕٔ-ْـٰ]/g, "")
      .replace(/[أإآٱ]/g, "ا").replace(/ة/g, "ه").replace(/ى/g, "ي").replace(/\s+/g, " ").trim();
  }
  function decodeEntities(s) {
    return String(s).replace(/&nbsp;|&#160;/g, " ").replace(/&quot;/g, '"').replace(/&#39;|&apos;/g, "'")
      .replace(/&lt;/g, "<").replace(/&gt;/g, ">")
      .replace(/&#(\d+);/g, (m, n) => String.fromCodePoint(+n))
      .replace(/&#x([0-9a-f]+);/gi, (m, n) => String.fromCodePoint(parseInt(n, 16)))
      .replace(/&amp;/g, "&");
  }
  function text(html) {
    return decodeEntities(String(html).replace(/<br\s*\/?>/gi, " ").replace(/<[^>]+>/g, " ")).replace(/[\s‏‎]+/g, " ").trim();
  }
  function ymd(y, m, d) {
    const t = new Date(Date.UTC(y, m, d));
    return t.getUTCFullYear() + String(t.getUTCMonth() + 1).padStart(2, "0") + String(t.getUTCDate()).padStart(2, "0");
  }

  /* ---- the day: a match day runs 04:00 to 04:00 Riyadh time, so late games stay with their evening ---- */
  function dayOf(now, offset) {
    const r = new Date(now + (RIYADH - 240) * 60000); // shift so 04:00 Riyadh reads as midnight UTC
    const y = r.getUTCFullYear(), m = r.getUTCMonth(), d = r.getUTCDate() + (offset || 0);
    const start = Date.UTC(y, m, d, 4, 0) - RIYADH * 60000;
    const c = new Date(Date.UTC(y, m, d));
    return { y: c.getUTCFullYear(), m: c.getUTCMonth(), d: c.getUTCDate(), start, end: start + 864e5 };
  }
  const riyadhMinutes = t => Math.floor(((t / 60000 + RIYADH) % 1440 + 1440) % 1440);

  /* ---- kooora: the link to a day's article on the channels page (null until it is published) ---- */
  function findDayLink(html, day) {
    const want = fold(`-${day.d}-${MONTHS[day.m]}-${day.y}`);
    const re = /href=["']([^"']+)["']/g;
    let m;
    while ((m = re.exec(String(html)))) {
      const h = decodeEntities(m[1]);
      let d = h;
      try { d = decodeURIComponent(h); } catch (e) { /* keep as is */ }
      const f = fold(d);
      if (f.includes("جدول-مباريات-اليوم") && f.includes(want) && /\/blt[0-9a-z]+\/?$/i.test(d)) {
        return /^https?:/i.test(h) ? h : KOOORA + (h.startsWith("/") ? "" : "/") + h;
      }
    }
    return null;
  }

  /* ---- kooora: one row per match, under the competition heading just before each table ---- */
  function heading(chunk) {
    const pick = list => list.map(t => t.replace(/^\s*\d+\s*[.)-]\s*/, "")).filter(t => t && t.length < 100 && !/^المباراه/.test(fold(t)));
    const hs = pick([...chunk.matchAll(/<(h[1-6]|strong|b)\b[^>]*>([\s\S]*?)<\/\1>/gi)].map(x => text(x[2])));
    if (hs.length) return hs[hs.length - 1];
    const ps = pick([...chunk.matchAll(/<p\b[^>]*>([\s\S]*?)<\/p>/gi)].map(x => text(x[1])));
    return ps.length ? ps[ps.length - 1] : "";
  }
  function splitHead(h) {
    const i = h.search(/\s[-–—]\s/);
    return i > 0 ? [h.slice(0, i).trim(), h.slice(i).replace(/^\s*[-–—]\s*/, "").trim()] : [h.trim(), ""];
  }
  function parseDay(html) {
    const s = String(html), out = [];
    const re = /<table\b[\s\S]*?<\/table>/gi;
    let m, prev = 0;
    while ((m = re.exec(s))) {
      const [comp, round] = splitHead(heading(s.slice(Math.max(prev, m.index - 6000), m.index)));
      const slug = slugOf(comp);
      for (const r of m[0].matchAll(/<tr\b[\s\S]*?<\/tr>/gi)) {
        const c = [...r[0].matchAll(/<t[dh]\b[^>]*>([\s\S]*?)<\/t[dh]>/gi)].map(x => text(x[1]));
        if (c.length < 3 || /^المباراه/.test(fold(c[0]))) continue;
        let teams = c[0].split(/\s+[-–—]\s+/);
        if (teams.length !== 2) teams = c[0].split(/\s*[-–—]\s*/);
        if (teams.length !== 2 || !teams[0] || !teams[1]) continue;
        const tm = c[1].match(/(\d{1,2})\s*[:：]\s*(\d{2})/);
        out.push({
          comp, round, slug, home: teams[0].trim(), away: teams[1].trim(),
          hm: tm ? (+tm[1] % 24) * 60 + (+tm[2]) : null,
          ch: c[2] && c[2] !== "-" ? c[2] : "", com: c[3] && c[3] !== "-" ? c[3] : ""
        });
      }
      prev = m.index + m[0].length;
    }
    return out;
  }

  /* ---- competitions: kooora's Arabic heading -> ESPN league, a short label, the usual Saudi broadcaster ---- */
  const COMPS = [
    [/دوري روشن|الدوري السعودي للمحترفين|^الدوري السعودي$/, "ksa.1", "دوري روشن", "ثمانية"],
    [/كاس (?:خادم الحرمين|الملك السعودي|الملك)/, "ksa.kings.cup", "كأس الملك", "ثمانية"],
    [/السوبر السعودي/, "", "السوبر السعودي", "ثمانية"],
    [/ابطال اسيا للنخبه|ابطال اسيا النخبه/, "afc.champions", "أبطال آسيا للنخبة", "beIN SPORTS"],
    [/ابطال اسيا 2|ابطال اسيا الثاني/, "afc.cup", "أبطال آسيا 2", ""],
    [/كاس اسيا/, "afc.asian.cup", "كأس آسيا", ""],
    [/ابطال اوروبا/, "uefa.champions", "أبطال أوروبا", "beIN SPORTS"],
    [/الدوري الاوروبي/, "uefa.europa", "الدوري الأوروبي", "beIN SPORTS"],
    [/دوري المؤتمر|المؤتمر الاوروبي|دوري المؤتمر الاوروبي/, "uefa.europa.conf", "دوري المؤتمر", "beIN SPORTS"],
    [/كاس الاتحاد الانجليزي/, "eng.fa", "كأس الاتحاد الإنجليزي", ""],
    [/كاس الرابطه الانجليزيه/, "eng.league_cup", "كأس الرابطة الإنجليزية", ""],
    [/الدوري الانجليزي/, "eng.1", "الدوري الإنجليزي", "beIN SPORTS"],
    [/كاس ملك اسبانيا/, "esp.copa_del_rey", "كأس ملك إسبانيا", ""],
    [/السوبر الاسباني/, "esp.super_cup", "السوبر الإسباني", ""],
    [/الدوري الاسباني/, "esp.1", "الدوري الإسباني", "beIN SPORTS"],
    [/كاس ايطاليا/, "ita.coppa_italia", "كأس إيطاليا", ""],
    [/الدوري الايطالي/, "ita.1", "الدوري الإيطالي", "stc tv"],
    [/كاس المانيا/, "ger.dfb_pokal", "كأس ألمانيا", ""],
    [/الدوري الالماني/, "ger.1", "الدوري الألماني", ""],
    [/كاس فرنسا/, "fra.coupe_de_france", "كأس فرنسا", ""],
    [/الدوري الفرنسي/, "fra.1", "الدوري الفرنسي", "beIN SPORTS"],
    [/الدوري التركي/, "tur.1", "الدوري التركي", ""],
    [/الدوري البرتغالي/, "por.1", "الدوري البرتغالي", ""],
    [/الدوري الهولندي/, "ned.1", "الدوري الهولندي", ""],
    [/الدوري الامريكي/, "usa.1", "الدوري الأمريكي", ""],
    [/ابطال افريقيا/, "caf.champions", "أبطال أفريقيا", ""],
    [/الكونفدراليه/, "caf.confed", "الكونفدرالية الأفريقية", ""],
    [/كاس العالم للانديه/, "fifa.cwc", "كأس العالم للأندية", ""]
  ];
  function compOf(name) { const f = fold(name); return COMPS.find(c => c[0].test(f)) || null; }
  function slugOf(name) { const c = compOf(name); return c ? c[1] : ""; }
  const labelOf = slug => { const c = slug && COMPS.find(x => x[1] === slug); return c ? c[2] : ""; };
  const broadcasterOf = slug => { const c = slug && COMPS.find(x => x[1] === slug); return c ? c[3] : ""; };
  // what to show when kooora's table is not available
  const KEY_SLUGS = ["ksa.1", "ksa.kings.cup", "afc.champions", "uefa.champions", "uefa.europa", "eng.1", "esp.1", "ita.1", "ger.1", "fra.1"];

  /* the leagues to ask for scores: each table's own. A table kooora left without its name is looked for by its channel */
  function slugsFor(rows) {
    const L = rows.map(r => r.slug).filter(Boolean);
    rows.forEach(r => { if (!r.comp) L.push(...(/ثمانيه/.test(fold(r.ch)) ? ["ksa.1", "ksa.kings.cup"] : KEY_SLUGS)); });
    return L.length || rows.length ? [...new Set(L)] : KEY_SLUGS;
  }

  /* ---- ESPN scoreboard -> events ---- */
  function parseEspn(json, slug) {
    const j = typeof json === "string" ? JSON.parse(json) : json;
    return ((j && j.events) || []).map(e => {
      const c = (e.competitions || [])[0] || {}, st = c.status || e.status || {}, ty = st.type || {};
      const side = w => {
        const x = (c.competitors || []).find(k => k.homeAway === w) || {}, t = x.team || {};
        return {
          name: t.displayName || "", short: t.shortDisplayName || t.name || "", abbr: t.abbreviation || "",
          logo: t.logo || "", score: x.score != null && x.score !== "" ? String(x.score) : "",
          pen: x.shootoutScore != null ? String(x.shootoutScore) : "", winner: !!x.winner
        };
      };
      return {
        id: slug + ":" + e.id, slug, t: Date.parse(e.date || c.date), state: ty.state || "pre", status: ty.name || "",
        detail: ty.shortDetail || ty.detail || "", clock: st.displayClock || "", home: side("home"), away: side("away")
      };
    }).filter(e => e.t);
  }

  /* ---- matching kooora's Arabic names to ESPN's: consonant skeletons in one alphabet ---- */
  const AR = { "ب": "b", "ت": "t", "ث": "t", "ج": "g", "ح": "h", "خ": "k", "د": "d", "ذ": "d", "ر": "r", "ز": "z", "س": "s", "ش": "s",
    "ص": "s", "ض": "d", "ط": "t", "ظ": "z", "غ": "g", "ف": "f", "ق": "k", "ك": "k", "ل": "l", "م": "m", "ن": "n", "ه": "h" };
  const squeeze = s => s.replace(/(.)\1+/g, "$1");
  // keep="al": names like إلتشي (Elche) or ألافيس (Alavés) start with ال that is not the article
  function skelAr(s, keepAl) {
    let f = fold(s);
    if (!keepAl) f = f.replace(/(^|\s)(?:ال)/g, "$1");
    f = f.replace(/تش/g, "ش").replace(/ه(?=\s|$)/g, "");
    let o = "";
    for (const ch of f) o += AR[ch] || "";
    return squeeze(o);
  }
  function skelLa(s) {
    let x = String(s || "").normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase().replace(/[^a-z\s]/g, " ");
    x = " " + x + " ";
    x = x.replace(/\s(?:al|el|fc|cf|sc|ac|afc|cd|ud|sd|rc|sv|vfb|vfl|fk|sk|as|ss|us|club|de|del|the)(?=\s)/g, " ");
    x = x.replace(/tsch|tch|sch|sh|ch/g, "s").replace(/ph/g, "f").replace(/th/g, "t").replace(/kh/g, "k").replace(/gh/g, "g")
      .replace(/ck|qu|q/g, "k").replace(/c(?=[eiy])/g, "s").replace(/c/g, "k").replace(/x/g, "ks").replace(/j/g, "g")
      .replace(/v/g, "f").replace(/p/g, "b").replace(/[aeiouyw\s]/g, "");
    return squeeze(x);
  }
  function dice(a, b) {
    if (!a || !b) return 0;
    if (a === b) return 1;
    if (a.length >= 3 && b.length >= 3 && (a.includes(b) || b.includes(a))) return 0.9;
    if (a.length < 2 || b.length < 2) return a[0] === b[0] ? 0.4 : 0;
    const grams = s => { const g = new Map(); for (let i = 0; i < s.length - 1; i++) { const k = s.slice(i, i + 2); g.set(k, (g.get(k) || 0) + 1); } return g; };
    const A = grams(a), B = grams(b);
    let n = 0;
    for (const [k, v] of A) if (B.has(k)) n += Math.min(v, B.get(k));
    return 2 * n / (a.length - 1 + b.length - 1);
  }
  function teamSim(ar, team) {
    const n = skelLa(team.name), s = skelLa(team.short);
    return Math.max(...[skelAr(ar), skelAr(ar, true)].map(a => Math.max(dice(a, n), dice(a, s))));
  }
  const minuteGap = (a, b) => { const d = ((a - b) % 1440 + 1440) % 1440; return d > 720 ? 1440 - d : d; };

  /* ---- one list for the day: kooora's rows with ESPN's score where the two agree ---- */
  function merge(rows, events, day) {
    const evs = events.filter(e => e.t >= day.start && e.t < day.end), used = new Set(), hits = new Array(rows.length).fill(null);
    const near = r => evs.filter(e => !used.has(e.id) && (!r.slug || e.slug === r.slug) && (r.hm == null || minuteGap(riyadhMinutes(e.t), r.hm) <= 25));
    const best = (r, cands) => {
      let b = null, bs = -1, swap = false;
      cands.forEach(e => {
        const s1 = teamSim(r.home, e.home) + teamSim(r.away, e.away), s2 = teamSim(r.home, e.away) + teamSim(r.away, e.home);
        if (Math.max(s1, s2) > bs) { bs = Math.max(s1, s2); b = e; swap = s2 > s1; }
      });
      return { e: b, s: bs, swap };
    };
    // 1) the names agree, or it is the only game of that competition at that time
    rows.forEach((r, i) => {
      const c = near(r), b = best(r, c);
      if (b.e && (b.s >= 0.7 || (r.slug && c.length === 1 && b.s >= 0.15))) { used.add(b.e.id); hits[i] = b; }
    });
    // 2) what is left: one game left over in that competition at that time is this one
    rows.forEach((r, i) => {
      if (hits[i] || !r.slug) return;
      const c = near(r);
      if (c.length === 1) { const b = best(r, c); used.add(b.e.id); hits[i] = b; }
    });
    return rows.map((r, i) => fromRow(r, hits[i] ? hits[i].e : null, !!(hits[i] && hits[i].swap), day, i));
  }
  function fromRow(r, e, swap, day, i) {
    const t = e ? e.t : (r.hm == null ? null : Date.UTC(day.y, day.m, day.d) + (r.hm - RIYADH) * 60000 + (r.hm < 240 ? 864e5 : 0));
    const H = e ? (swap ? e.away : e.home) : null, A = e ? (swap ? e.home : e.away) : null;
    return {
      key: e ? e.id : "k:" + day.y + day.m + day.d + ":" + i + ":" + r.home + "-" + r.away,
      comp: labelOf(r.slug) || r.comp || (e ? labelOf(e.slug) : ""), round: r.round, slug: r.slug || (e ? e.slug : ""), t,
      home: { ar: r.home, logo: H ? H.logo : "", score: H ? H.score : "", pen: H ? H.pen : "", winner: H ? H.winner : false },
      away: { ar: r.away, logo: A ? A.logo : "", score: A ? A.score : "", pen: A ? A.pen : "", winner: A ? A.winner : false },
      state: e ? e.state : "", status: e ? e.status : "", detail: e ? e.detail : "", clock: e ? e.clock : "",
      ch: r.ch, com: r.com, live: !!e
    };
  }
  /* ESPN alone (kooora's table missing): the main leagues, with the usual broadcaster */
  function fromEspn(events, day, names) {
    return events.filter(e => e.t >= day.start && e.t < day.end).sort((a, b) => a.t - b.t).map(e => ({
      key: e.id, comp: labelOf(e.slug), round: "", slug: e.slug, t: e.t,
      home: { ar: (names && names[e.home.name]) || e.home.short || e.home.name, logo: e.home.logo, score: e.home.score, pen: e.home.pen, winner: e.home.winner },
      away: { ar: (names && names[e.away.name]) || e.away.short || e.away.name, logo: e.away.logo, score: e.away.score, pen: e.away.pen, winner: e.away.winner },
      state: e.state, status: e.status, detail: e.detail, clock: e.clock, ch: broadcasterOf(e.slug), com: "", live: true
    }));
  }

  /* ---- a channel's name, read the way a person reads it ----
     Lists write one channel in many ways: |AR| beIN SPORTS 1 ᶠᴴᴰ, AR_BEIN_SPORTS_1_HD, BEIN1 4K, بي ان سبورت ١, SSC2.
     chanOf() says the brand (b), the number (n), which of the brand's lines it is (sub: max, xtra, news, movies…), whether
     it is another country's edition (fo), how good the picture is (q) and whether it is only a heading in the list (junk).
     A number that belongs to the picture (4K, 1080p, H265, 50fps) is never the channel's number. */
  const SP_EN = "(?: ?sports?| ?sprots?| ?sprts?)", SP_AR = "(?: ?سبورتس?| ?سبورتز| ?الرياضيه)";
  const BRANDS = [
    ["bein", `b ?e ?i ?n${SP_EN}?|bien${SP_EN}|bn${SP_EN}|بي ان${SP_AR}?|بيان${SP_AR}|بين${SP_AR}`],
    ["thmanyah", `t+h*[ae]*m+[ae]*n+(?:i+y*|y+)[ae]+h?${SP_EN}?|ثماني(?:ه|ا)${SP_AR}?`],
    ["ssc", `s ?s ?c${SP_EN}?|اس ?اس ?سي${SP_AR}?`],
    ["shahid", `shahid(?: ?vip)?${SP_EN}?|شاهد${SP_AR}?`],
    ["ad", `(?:abu ?dh?abi|ad)${SP_EN}|ابو ?ظبي${SP_AR}`],
    ["onsport", `on ?(?:time ?)?${SP_EN}|اون ?(?:تايم ?)?${SP_AR}`],
    ["alkass", `al ?kass?|الكاس`],
    ["dubai", `dubai${SP_EN}|دبي${SP_AR}`],
    ["starz", `starz ?play${SP_EN}?|starz${SP_EN}|ستارز ?بلاي${SP_AR}?`],
    ["ksa", `(?:ksa|saudi)${SP_EN}|السعوديه${SP_AR}`],
    ["stc", `stc(?: ?tv)?${SP_EN}?|اس ?تي ?سي(?: ?تي ?في)?|jawwy(?: ?tv)?`],
    ["mbc", `mbc|ام ?بي ?سي`],
    ["kuwait", `kuwait${SP_EN}|الكويت${SP_AR}`], ["oman", `oman${SP_EN}|عمان${SP_AR}`], ["bahrain", `bahrain${SP_EN}|البحرين${SP_AR}`],
    ["sharjah", `sharjah${SP_EN}|الشارقه${SP_AR}`], ["jordan", `jordan${SP_EN}|الاردن${SP_AR}`], ["iraq", `iraq(?:ia|iya)?${SP_EN}|العراقيه${SP_AR}`],
    ["arryadia", `(?:al )?ar+[iy]{1,2}adi?y?a|المغربيه${SP_AR}|الرياضيه المغربيه`], ["nile", `nile${SP_EN}|نايل${SP_AR}|النيل للرياضه`], ["dazn", `dazn|دازن`]
  ];
  const ANY = new RegExp(` (?:${BRANDS.map(b => b[1]).join("|")})`);     // most of a big list is none of these: out at once
  BRANDS.forEach(b => { b[1] = new RegExp(` (?:${b[1]})(?= )`, "g"); });
  const CAPS = { "ᴀ": "a", "ʙ": "b", "ᴄ": "c", "ᴅ": "d", "ᴇ": "e", "ꜰ": "f", "ɢ": "g", "ʜ": "h", "ɪ": "i", "ᴊ": "j", "ᴋ": "k", "ʟ": "l", "ᴍ": "m",
    "ɴ": "n", "ᴏ": "o", "ᴘ": "p", "ǫ": "q", "ʀ": "r", "ꜱ": "s", "ᴛ": "t", "ᴜ": "u", "ᴠ": "v", "ᴡ": "w", "ʏ": "y", "ᴢ": "z" };
  const set = t => new Set(t.split(" "));
  const NUMS = { one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, seven: 7, eight: 8, "الاول": 1, "الاولي": 1, "الثاني": 2, "الثانيه": 2,
    "الثالث": 3, "الثالثه": 3, "الرابع": 4, "الرابعه": 4, "واحد": 1, "اثنين": 2, "ثلاثه": 3, "اربعه": 4, "خمسه": 5, "سته": 6 };
  const SUBS = [["max", set("max ماكس")], ["xtra", set("xtra extra اكسترا")], ["news", set("news اخبار الاخباريه الاخبار")],
    ["movies", set("movie movies film films cinema premiere افلام سينما")], ["series", set("series drama مسلسلات دراما")], ["kids", set("kids junior jeem baraem اطفال جيم براعم")],
    ["food", set("gourmet food fatafeat فتافيت")], ["afc", set("afc")], ["nba", set("nba")], ["asia", set("asia اسيا")], ["event", set("event events ppv")],
    ["premium", set("premium prem بريميوم بريميم")], ["plus", set("plus بلس")]];
  const LOOSE = set("premium plus event");      // behind the number these only praise the picture: beIN SPORTS 1 PREMIUM
  const MBCS = { "اكشن": "action", "دراما": "drama", "مصر": "masr", "العراق": "iraq", "ماكس": "max", "بوليوود": "bollywood", "فور": "4" };
  const HOME = set("ar ara arab arabic عربي عربيه العربيه mena ksa sa saudi السعوديه uae ae qa qatar kw eg egypt مصر");
  const AWAY = set("en eng english انجليزي uk gb us usa ca can canada fr fra french france فرنسي فرنسا tr tur turk turkey turkish turkiye spor تركي تركيا " +
    "es esp spanish spain pt por portugal br de ger german germany ita italy nl ned au aus australia nz indo indonesia th thai thailand malaysia singapore hk ph philippines india pk gr pl ro bg ru");
  function plain(name) {
    let x = String(name || "");
    if (!/^[ -~؀-ۿ]*$/.test(x)) x = x
      .replace(/[\u{1F1E6}-\u{1F1FF}]{2}/gu, f => " " + [...f].map(c => String.fromCharCode(c.codePointAt(0) - 0x1F1E6 + 97)).join("") + " ") // a flag: its country's letters
      .normalize("NFKD").replace(/[̀-ͯ]/g, "").replace(/[ᴀ-ᴢʀʙɢɪɴʜʟʏǫꜰꜱ]/g, c => CAPS[c] || c);
    x = x.replace(/[٠-٩]/g, d => "٠١٢٣٤٥٦٧٨٩".indexOf(d)).replace(/[۰-۹]/g, d => "۰۱۲۳۴۵۶۷۸۹".indexOf(d));
    return " " + fold(x).toLowerCase().replace(/[^a-z0-9ء-ي]+/g, " ").trim() + " ";
  }
  function readChan(name, cat) {
    let x = plain(name), q = 3;
    if (!ANY.test(x)) return { b: "", n: null, sub: "", fo: false, q, junk: false, x };
    // the picture first, so its numbers are out of the way
    const pic = (re, v) => { x = x.replace(re, () => { if (v != null) q = Math.max(q === 3 ? -9 : q, v); return " "; }); };
    x = x.replace(/ [hx] ?26[45](?=[ a-z])/g, " ").replace(/ (?:hevc|avc)(?= )/g, " ").replace(/ (?:24|25|30|50|60) ?fps(?= )/g, " ");
    pic(/ (?:2160|1440) ?[pi]?(?= )/g, 3.4); pic(/ 1080 ?[pi]?(?= )/g, 5); pic(/ 720 ?[pi]?(?= )/g, 4); pic(/ (?:576|540|480|360|240) ?[pi]?(?= )/g, 1);
    x = x.replace(/(\d)(uhd|fhd|qhd|hd|sd|hq|lq|[48]k)(?= )/g, "$1 $2").replace(/ (uhd|fhd|qhd|hd|sd)(\d{1,2})(?= )/g, " $1 $2");
    pic(/ (?:uhd|[48] ?k|hdr ?(?:10)?|dolby)(?= )/g, 3.4); pic(/ (?:fhd|full ?hd)(?= )/g, 5); pic(/ (?:qhd|hd|hq)(?= )/g, 4); pic(/ (?:sd|lq|low)(?= )/g, 1);
    if (/ (?:backup|bk|test|اختبار|احتياط) /.test(x)) { q -= 3; x = x.replace(/ (?:backup|bk|test|اختبار|احتياط)(?= )/g, " "); }
    x = x.replace(/([a-zء-ي])(\d)/g, "$1 $2").replace(/(\d)([a-zء-ي])/g, "$1 $2").replace(/ (?:vip|raw|live|high|multi|sat|قناه|قنوات)(?= )/g, " ").replace(/ +/g, " ");
    let b = "", end = 0, start = 0;
    for (const [k, re] of BRANDS) {
      re.lastIndex = 0;
      let m; while ((m = re.exec(x))) { b = k; start = m.index; end = re.lastIndex; }    // the last mention: |AR.BEIN| BEIN SPORTS 3
      if (b) break;
    }
    if (!b) return { b: "", n: null, sub: "", fo: false, q, junk: false, x };
    const before = x.slice(0, start).trim().split(" ").filter(Boolean), rest = x.slice(end).trim().split(" ").filter(Boolean);
    let n = null, at = rest.findIndex(w => /^\d{1,2}$/.test(w) || NUMS[w]);
    if (at >= 0) n = NUMS[rest[at]] || +rest[at];
    else { at = 99; const w = before[before.length - 1]; if (/^\d{1,2}$/.test(w || "")) n = +w; }           // 1 BEIN SPORTS
    if (n === 0) n = null;
    const cw = plain(cat).trim().split(" ");
    let sub = "";
    for (const [k, words] of SUBS) if (rest.some((w, i) => words.has(w) && (i < at || !LOOSE.has(k)))) { sub = k; break; }
    if (!sub && b !== "mbc") for (const k of ["movies", "series", "kids"]) if (cw.some(w => SUBS.find(s => s[0] === k)[1].has(w))) sub = k;
    if (b === "mbc" && n == null) { const w = rest.find(w => MBCS[w] || !HOME.has(w)); sub = w ? MBCS[w] || w : ""; if (sub === "4") { n = 4; sub = ""; } }
    // whose edition: the name says it, or else the group it sits in
    const names = before.concat(rest), fo = names.some(w => AWAY.has(w)) || (!names.some(w => HOME.has(w)) && cw.some(w => AWAY.has(w)) && !cw.some(w => HOME.has(w)));
    const junk = n == null && /[#=*~▬▂▃━═─★☆●■◆►◄]{2,}/.test(String(name));
    return { b, n, sub, fo, q, junk, x };
  }
  const READ = new WeakMap();
  function chanOf(it) { let c = READ.get(it); if (!c) { c = readChan(it.name, it.cat); READ.set(it, c); } return c; }

  /* ---- a channel name from the table -> what to look for in an IPTV list ---- */
  function channelQueries(ch) {
    let last = null;
    return String(ch || "").split(/[،,\/|+&]|\s[-–]\s|\sو(?=\s|\d)/).map(p => {
      const label = p.trim(); if (!label) return null;
      const c = readChan(label, "");
      if (c.b) return (last = { brand: c.b, num: c.n, sub: c.sub, fo: c.fo, label });
      const m = last && /^(?:(max|xtra|extra) ?)?(\d{1,2})$/.exec(c.x.trim());                       // beIN Sports 1 / 2
      return m ? { brand: last.brand, num: +m[2], sub: m[1] ? (m[1] === "max" ? "max" : "xtra") : last.sub, fo: last.fo, label: last.label.replace(/\s*\d+\s*$/, "") + " " + label } : null;
    }).filter(Boolean);
  }
  /* that channel's streams in the list, the best picture first; without a number, the whole line in channel order */
  function iptvPick(list, q) {
    const out = [];
    (list || []).forEach(it => {
      const c = chanOf(it);
      if (c.b !== q.brand || c.junk || c.sub !== (q.sub || "") || (c.fo && !q.fo)) return;             // beIN MAX 1 is not beIN 1, nor is the French one
      if (q.num != null && c.n !== q.num) return;
      out.push({ it, n: c.n == null ? 99 : c.n, s: c.q + (q.fo && c.fo ? 4 : 0) });
    });
    return out.sort((a, b) => (q.num == null ? a.n - b.n : 0) || b.s - a.s).map(x => x.it);
  }
  /* a channel this file has no name for: the ones in the list that say the same words */
  function textPick(list, label) {
    const w = plain(label).trim().split(" ").filter(x => x.length > 2 && !/^(?:قناه|الرياضيه|الرياضه|sports?|channel)$/.test(x));
    return w.length ? (list || []).filter(it => { const c = chanOf(it); return !c.b && w.every(t => c.x.includes(t)); }).slice(0, 24) : [];
  }
  /* does a programme's title (Arabic or English) name this team? */
  function saysTeam(title, ar) {
    const t = " " + fold(title).toLowerCase().replace(/[^a-z0-9ء-ي]+/g, " ").trim() + " ", f = fold(ar), bare = w => w.replace(/^ال/, "");
    if (t.includes(" " + f + " ")) return true;
    const loose = t.replace(/ (?:وال|بال|لل|ال|و)(?=[ء-ي]{3})/g, " ");                                    // والرياض، للهلال، وبيتيس
    if (f.length > 4 && loose.includes(" " + f.split(" ").map(bare).join(" ") + " ")) return true;
    // the longer word alone will do (بيتيس for ريال بيتيس), but not one that several clubs share
    const long = f.includes(" ") ? f.split(" ").map(bare).filter(w => w.length >= 5 && !/^(?:يونايتد|سيتي|مدريد|رياضي|اتلتيك|اتلتيكو|سبورتينج|سبورتنج|دينامو)$/.test(w)) : [];
    if (long.some(w => loose.includes(" " + w + " "))) return true;
    const la = t.replace(/[^a-z ]/g, " ").trim().split(/ +/).filter(Boolean), sk = [skelAr(ar), skelAr(ar, true)].filter(k => k.length >= 2).concat(long.map(w => skelAr(w, true)).filter(k => k.length >= 3));
    for (let n = 1; n <= 3; n++) for (let i = 0; i + n <= la.length; i++) {
      const g = la.slice(i, i + n).join(" "), k = skelLa(g);
      if (g.replace(/ /g, "").length >= 4 && k.length >= 2 && sk.some(s => s === k || (Math.min(s.length, k.length) >= 4 && dice(s, k) >= 0.85))) return true;
    }
    return false;
  }

  /* ---- a finished match's recap: YouTube's results page -> its videos -> the ones that are this match ---- */
  function parseYt(html) {
    const h = String(html), out = [], seen = new Set();
    let j = null, i = h.indexOf("ytInitialData");
    for (; i >= 0 && !j; i = h.indexOf("ytInitialData", i + 13)) {
      const m = /^ytInitialData["'\]]*\s*=\s*(['"{])/.exec(h.slice(i, i + 40)); if (!m) continue;
      const at = i + m[0].length - 1, end = h.indexOf("</script>", at);
      let t = h.slice(at, end < 0 ? undefined : end).trim().replace(/;\s*$/, "");
      if (m[1] !== "{") t = t.slice(1, t.lastIndexOf(m[1])).replace(/\\x([0-9a-f]{2})/gi, (x, c) => String.fromCharCode(parseInt(c, 16))).replace(/\\\\/g, "\\");
      try { j = JSON.parse(t); } catch (e) { const k = t.lastIndexOf("}"); try { j = JSON.parse(t.slice(0, k + 1)); } catch (x) { j = null; } }
    }
    const txt = o => !o ? "" : typeof o === "string" ? o : o.simpleText || o.content || (o.runs || []).map(r => r.text).join("");
    const add = v => { if (/^[\w-]{11}$/.test(v.v || "") && !seen.has(v.v)) { seen.add(v.v); out.push(v); } };
    const all = o => { const r = []; (function w(x) { if (typeof x === "string") r.push(x); else if (x && typeof x === "object") Object.values(x).forEach(w); })(o); return r; };
    (function walk(o) {
      if (!o || typeof o !== "object") return;
      const r = o.videoRenderer || o.videoWithContextRenderer || o.compactVideoRenderer;
      if (r && r.videoId) add({ v: r.videoId, t: txt(r.title) || txt(r.headline), by: txt(r.ownerText) || txt(r.longBylineText) || txt(r.shortBylineText), len: secs(txt(r.lengthText)), ago: txt(r.publishedTimeText) });
      const l = o.lockupViewModel;
      if (l && l.contentId && /VIDEO/.test(l.contentType || "VIDEO")) {
        const w = all(l), d = w.find(x => /^\d{1,2}(?::\d{2}){1,2}$/.test(x)), md = ((l.metadata || {}).lockupMetadataViewModel) || {};
        const rows = all(md.metadata || {}).filter(x => x.length < 60 && !/^[A-Z_]+$|^https?:|^\//.test(x));
        add({ v: l.contentId, t: txt(md.title), by: rows[0] || "", len: secs(d), ago: w.find(x => AGO.test(x)) || "" });
      }
      Object.values(o).forEach(walk);
    })(j);
    return out;
  }
  const secs = t => { const p = String(t || "").replace(/[٠-٩]/g, d => "٠١٢٣٤٥٦٧٨٩".indexOf(d)).match(/^\d{1,2}(?::\d{2}){1,2}$/); return p ? p[0].split(":").reduce((a, b) => a * 60 + +b, 0) : 0; };
  const AGO = /(?:قبل|منذ)\s+\S+|\bago\b/;
  /* the least time since it was put up, in ms ("قبل يومين" is two days or more); null when the page does not say */
  function agoMs(t) {
    const x = fold(String(t || "")).replace(/[٠-٩]/g, d => "٠١٢٣٤٥٦٧٨٩".indexOf(d)).toLowerCase(); if (!x || !AGO.test(x)) return null;
    const U = [[/ثاني|ثواني|second/, 1e3], [/دقيق|دقايق|دقائق|minute/, 6e4], [/ساع|hour/, 36e5], [/يوم|ايام|day/, 864e5], [/اسبوع|اسابيع|week/, 6048e5], [/شهر|اشهر|شهور|month/, 2592e6], [/سنه|سنوات|عام|اعوام|year/, 31536e6]].find(u => u[0].test(x));
    if (!U) return null;
    const n = /(\d+)/.exec(x), two = /تين|ان\b|ين(?=\s|$)|يومين|شهرين|عامين/.test(x);
    return (n ? +n[1] : two ? 2 : 1) * U[1];
  }
  const NOT_IT = /بث مباشر|مباشر الان|مشاهده مباراه|\blive\b|توقع|تشكيل|موعد|قبل (?:ال)?مباراه|قبل المواجهه|محاكاه|بلايستيشن|e ?football|\bpes\b|\bfifa\b|\bfc ?2\d\b|gameplay|simulation|\bps ?[45]\b|مؤتمر|تصريح|رده? فعل|ردود|reaction|preview|prediction|lineup|press conference|تحليل|استوديو|كواليس|راديو|تعليق صوتي/;
  const OFFICIAL = /ثماني[هة]|thmanyah|bein ?sports|\bssc\b|roshn|روشن|الدوري السعودي|\bspl\b|laliga|la liga|premier league|\buefa\b|serie a|bundesliga|ligue 1|saudi league|abu ?dhabi sports|ابوظبي الرياضيه|dubai sports|on ?(?:time )?sports|الكاس|alkass|\bafc\b|\bcaf\b|\bfifa\b/;
  function rankRecaps(list, m, now) {
    const hs = String(m.home.score || ""), as = String(m.away.score || ""), over = m.t ? m.t + 95 * 60e3 : 0;
    return (list || []).map(v => {
      const t = fold(v.t).toLowerCase().replace(/[٠-٩]/g, d => "٠١٢٣٤٥٦٧٨٩".indexOf(d)), by = fold(v.by).toLowerCase(), h = saysTeam(v.t, m.home.ar), a = saysTeam(v.t, m.away.ar);
      const sum = /ملخص|اهداف|highlights?|\bgoals\b|extended|لقطات/.test(t), score = hs !== "" && as !== "" && new RegExp(`(?:^|\\D)(?:${hs}\\s*[-–:xX×]\\s*${as}|${as}\\s*[-–:xX×]\\s*${hs})(?!\\d)`).test(t);
      let s = (h ? 5 : 0) + (a ? 5 : 0) + (sum ? 4 : 0) + (score ? 3 : 0) + (OFFICIAL.test(by) ? 4 : 0);
      if (NOT_IT.test(t)) s -= 10;
      if (/بالرسوم|رسوم متحركه|كرتون|animat|cartoon/.test(t)) s -= 6;                               // drawn, not filmed: only when there is nothing else
      if (/تم البث|streamed/i.test(v.ago || "")) s -= 5;                                             // was a live talk about the game
      if (v.len) s += v.len < 40 ? -6 : v.len < 75 ? -2 : v.len <= 15 * 60 ? 2 : v.len <= 25 * 60 ? 0 : v.len <= 50 * 60 ? -3 : -6;
      const age = agoMs(v.ago);
      if (age != null && over && now - age < over - 20 * 60e3) s -= 12;                              // put up before the final whistle: another game of theirs
      return Object.assign({}, v, { s, ok: (h && a ? sum || score || OFFICIAL.test(by) : (h || a) && sum && score) && s >= 9 });
    }).filter(v => v.ok).sort((x, y) => y.s - x.s);
  }

  root.SPORTS = { LIST_URL, MONTHS, KEY_SLUGS, slugsFor, fold, text, dayOf, riyadhMinutes, espnUrl, logoUrl, findDayLink, parseDay, parseEspn, merge,
    fromEspn, compOf, slugOf, labelOf, broadcasterOf, skelAr, skelLa, dice, teamSim, chanOf, readChan, channelQueries, iptvPick, textPick, saysTeam, parseYt, rankRecaps, agoMs };
})(typeof window !== "undefined" ? window : globalThis);
