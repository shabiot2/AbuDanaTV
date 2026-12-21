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
      comp: labelOf(r.slug) || r.comp, round: r.round, slug: r.slug, t,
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

  /* ---- a channel name from the table -> what to look for in an IPTV list ---- */
  const BRANDS = [
    ["bein", /bein|بي ان/i], ["thmanyah", /thmanyah|thamaniya|thmanya|thamanya|ثمانيه/i], ["ssc", /\bssc\b/i],
    ["shahid", /shahid|شاهد/i], ["ad", /abu ?dhabi|ابو ?ظبي|\bad ?sports?\b/i], ["onsport", /\bon ?(?:time ?)?sports?\b/i],
    ["alkass", /alkass|al kass|الكاس/i], ["dubai", /dubai ?sports?|دبي الرياضيه/i], ["starz", /starz/i],
    ["ksa", /ksa ?sports?|السعوديه الرياضيه/i], ["stc", /\bstc ?tv\b|jawwy/i], ["mbc", /\bmbc\b/i]
  ];
  function channelQueries(ch) {
    return String(ch || "").split(/[،,\/|+]|\s[-–]\s|\sو(?=\s)/).map(p => {
      const f = fold(p).toLowerCase(), b = BRANDS.find(x => x[1].test(f)), n = f.match(/(?:^|\D)(\d{1,2})(?!\d)/);
      return b ? { brand: b[0], num: n ? +n[1] : null, label: p.trim() } : null;
    }).filter(Boolean);
  }
  function iptvPick(list, q) {
    const re = (BRANDS.find(b => b[0] === q.brand) || [])[1];
    if (!re) return [];
    const out = [];
    (list || []).forEach(it => {
      const n = fold(it.name).toLowerCase();
      if (!re.test(n)) return;
      const nums = (n.match(/\d+/g) || []).map(Number);
      let s = 0;
      if (q.num != null) { if (!nums.includes(q.num)) return; s += 10; }
      if (/(?:^|\W)(?:ar|arab|arabic|mena|ksa|sa)(?:\W|$)|عربي|[ء-ي]/.test(n)) s += 3;
      if (/(?:^|\W)(?:en|eng|english|fr|french|tr|turk|turkey|usa|us|uk|au|es|max|xtra|xtra|premium|nba|plus)(?:\W|$)/.test(n)) s -= 4;
      if (/(?:^|\W)(?:hd|fhd)(?:\W|$)/.test(n)) s += 1;
      if (/(?:^|\W)(?:sd|low|backup)(?:\W|$)/.test(n)) s -= 1;
      out.push({ it, s });
    });
    return out.sort((a, b) => b.s - a.s).map(x => x.it);
  }

  root.SPORTS = { LIST_URL, MONTHS, KEY_SLUGS, fold, text, dayOf, riyadhMinutes, espnUrl, logoUrl, findDayLink, parseDay, parseEspn, merge,
    fromEspn, compOf, slugOf, labelOf, broadcasterOf, skelAr, skelLa, dice, teamSim, channelQueries, iptvPick };
})(typeof window !== "undefined" ? window : globalThis);
