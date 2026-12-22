/* ================= PROGRAMUL EiBi (doar în aplicație) =================
   EiBi (eibispace.de) = lista emisiunilor pe unde scurte, pe sezoane (A = vară, B = iarnă).
   Formatul CSV: kHz;Time(UTC);Days;ITU;Station;Lng;Target;Remarks;P;Start;Stop
   Aplicația folosește lista scurtă, verificată (sw-list.js). EiBi intră doar când aceea a expirat:
   EIBI.shortNow() scoate din el aceleași posturi mari, spre Europa. */
window.EIBI = (() => {
// benzile de radiodifuziune de pe afișaj (kHz)
const BANDS = [
  { m:'75', lo:3900,  hi:4000 },
  { m:'49', lo:5850,  hi:6250 },
  { m:'41', lo:7200,  hi:7600 },
  { m:'31', lo:9250,  hi:9990 },
  { m:'25', lo:11500, hi:12160 },
  { m:'22', lo:13500, hi:13900 },
  { m:'19', lo:15000, hi:15900 },
  { m:'16', lo:17450, hi:17900 },
];
const bandOf = f => BANDS.find(b => f >= b.lo && f <= b.hi) || null;
const COUNTRY = { CHN:'CHINA', TUR:'TURCIA', ROU:'ROMÂNIA', KOR:'COREEA DE SUD', VTN:'VIETNAM', KRE:'COREEA DE NORD', TWN:'TAIWAN', IND:'INDIA' };
const countryName = itu => COUNTRY[itu] || itu;

// zilele: gol = zilnic; „Mo-Fr”, „Sa,Su”, „1245” (1 = luni) – ce nu înțelegem e considerat activ
const DAY = { mo:1, tu:2, we:3, th:4, fr:5, sa:6, su:7 };
function onDay(days, dow){                  // dow: 1 = luni … 7 = duminică
  const d = (days || '').trim().toLowerCase();
  if(!d || d === 'daily') return true;
  if(/^[1-7]+$/.test(d)) return d.includes(String(dow));
  const range = d.match(/^(mo|tu|we|th|fr|sa|su)-(mo|tu|we|th|fr|sa|su)$/);
  if(range){ const a = DAY[range[1]], b = DAY[range[2]]; return a <= b ? dow >= a && dow <= b : dow >= a || dow <= b; }
  const list = d.split(/[,\s]+/).map(x => DAY[x]).filter(Boolean);
  if(list.length) return list.includes(dow);
  return true;
}
function parse(text){
  const out = [];
  for(const line of String(text || '').split(/\r?\n/)){
    const c = line.split(';');
    if(c.length < 9) continue;
    const f = parseFloat(c[0]), t = /^(\d{4})-(\d{4})$/.exec(c[1] || '');
    if(!isFinite(f) || !bandOf(f) || !t) continue;
    out.push({ f:Math.round(f), time:c[1], days:c[2], itu:(c[3] || '').trim(), station:(c[4] || '').trim(),
               lang:(c[5] || '').trim(), target:(c[6] || '').trim(), p:(c[8] || '').trim() });
  }
  return out;
}
const mins = hhmm => +hhmm.slice(0, 2) * 60 + +hhmm.slice(2, 4);
const forEurope = t => /\bEu|\bCEu|\bEEu|\bSEu|\bWEu|\bBal/.test(t);
/* posturile mari spre Europa din EiBi pentru ziua de azi, în forma listei scurte.
   P (persistența): 8 = inactiv; 4 / 5 = doar iarna / doar vara. */
function shortRows(list, stations, now = new Date()){
  const dow = (now.getUTCDay() + 6) % 7 + 1, summer = season(now)[0] === 'a';
  const best = new Map();
  for(const e of list){
    if(e.p === '8' || e.p === (summer ? '4' : '5') || !forEurope(e.target) || /DIGITAL/i.test(e.station) || !onDay(e.days, dow)) continue;
    const st = Object.keys(stations).find(k => stations[k].re.test(e.station)); if(!st) continue;
    const lang = e.lang.split(',')[0], k = e.time + st + lang, r = best.get(k);
    if(!r) best.set(k, { time:e.time, st, lang, f:e.f, kw:0, alt:0 });
    else if(!r.alt && r.f !== e.f) r.alt = e.f;
  }
  return [...best.values()];
}
// limbile de pe LANG (codurile EiBi)
const LANGS = [
  { id:'',   name:'TOATE' },   { id:'RO', name:'ROMÂNĂ' },   { id:'E', name:'ENGLEZĂ' },  { id:'F', name:'FRANCEZĂ' },
  { id:'I',  name:'ITALIANĂ' },{ id:'D',  name:'GERMANĂ' },  { id:'S', name:'SPANIOLĂ' },
];
// sezonul curent: A = sfârșitul lui martie → sfârșitul lui octombrie; B = iarna (B26 = iarna 2026/27)
function season(now = new Date()){
  const y = now.getUTCFullYear() % 100, mo = now.getUTCMonth() + 1;
  if(mo >= 4 && mo <= 10) return 'a' + String(y).padStart(2, '0');
  return 'b' + String(mo <= 3 ? y - 1 : y).padStart(2, '0');
}
return { BANDS, bandOf, parse, shortRows, mins, countryName, COUNTRY, season, onDay, LANGS };
})();
