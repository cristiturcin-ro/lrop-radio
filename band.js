/* ================= BAND: AIR ⇄ SW (aplicația Android și site-ul) =================
   - BAND comută între AIR (canalele de aviație) și SW (unde scurte). Afișajul și butoanele: dash.js.
   - SW = recepție reală, prin receptoare UberSDR (uber/UberDirectory.kt): câte unul pe zonă (Slovenia, Atena,
     Canare, Pennsylvania, Brazilia, India, Japonia). Lista din sw-list.js: ce emite ACUM, cu putere mare, spre
     zona receptorului; câte o frecvență pe post și limbă. Lista merge pe zone, deci ◀ ▶ schimbă rar receptorul.
     Nu se măsoară nimic dinainte. Radioul ține minte cât de bine s-a auzit fiecare post pe care l-ai ascultat;
     cele care s-au auzit slab trec la coada listei câteva zile.
   - Postul ascultat rămâne același când își schimbă frecvența la fix; când emisiunea se termină, afișajul o spune.
   - Rezerva: a doua frecvență a emisiunii (atingere pe rândul ȚARA).
   - Fiecare bandă își ține minte ultimul post. BAND ținut apăsat = alegi receptorul (sau AUTOMAT).
   - Sunetul: în aplicație îl redă partea nativă (LropNative), pe site websw.js (LROP_WEB: alte receptoare, doar EU și ME).
   Lucrează pe interiorul radioului (R, dat de mobile.html la init). */
window.LROP_BAND = (() => {
document.write('<script src="sw-list.js"><\/script><script src="dash.js"><\/script>');   // se încarcă imediat după band.js
const N = window.LropNative || window.LROP_WEB, CFG = window.RADIO_CONFIG;
const SWBAND = { name:'SW', lo:3900, hi:17900, mode:'AM', step:5 };
const store = {
  get(k, d){ try{ const v = localStorage.getItem('lropm.' + k); return v == null ? d : JSON.parse(v); }catch(e){ return d; } },
  set(k, v){ try{ localStorage.setItem('lropm.' + k, JSON.stringify(v)); }catch(e){} },
};
let R = null, DASH = null, band = 'AIR';
let AIR_CH = [], AIR_FEEDS = [], AIR_BANDS = [];
let rows = [], sched = [];            // emisiunile zilei (lista scurtă) · EiBi, pentru când lista scurtă a expirat
let stations = [];                    // ce arată radioul acum
let soon = null;                      // nimic în eter: ora (UTC, minute) la care încep posturile arătate
const WEAK = 10, WEAK_DAYS = 3;       // SNR (dB) sub care un post trece la coadă, și pentru câte zile
let heard = store.get('swheard', {});  // „post|zonă|kHz” → [SNR mediu, când]
let langEmpty = false;                // limba aleasă nu are nimic acum (lista arată toate limbile)
const objs = new Map();               // post + limbă → obiect-canal, același toată ziua (S.feed nu se schimbă)
const mem = store.get('bandmem', { AIR:null, SW:null });
let lang = store.get('lang', '');
const langName = () => (EIBI.LANGS.find(l => l.id === lang) || EIBI.LANGS[0]).name;
const isSw = c => !!c && c.group === 'SW';
const curSw = () => R && isSw(R.S.feed) ? R.S.feed : null;
const picked = () => curSw() || (R && band === 'SW' && isSw(R.CH[R.S.ch]) ? R.CH[R.S.ch] : null);   // și cu radioul oprit

/* ---------------- lista scurtă ---------------- */
function loadRows(now = new Date()){
  const L = window.SW_LIST, day = now.toISOString().slice(0, 10);
  const src = day >= L.from && day <= L.to
    ? L.rows.map(r => { const p = r.split(' '); return { zone:p[0], time:p[1], st:p[2], lang:p[3], f:+p[4], kw:+p[5], alt:+p[6] || 0, days:p[7] || '' }; })
        .filter(r => EIBI.onDay(r.days, (now.getUTCDay() + 6) % 7 + 1))
    : EIBI.shortRows(sched, L.stations, now);
  rows = src.filter(r => !Array.isArray(N.zones) || N.zones.includes(r.zone)).map(r => { const s = EIBI.mins(r.time), e = EIBI.mins(r.time.slice(5)) || 1440;
    return Object.assign(r, { s, e: e <= s ? e + 1440 : e }); });
}
const inRow = (r, t) => (t >= r.s && t < r.e) || (t + 1440 >= r.s && t + 1440 < r.e);
const utc = d => d.getUTCHours() * 60 + d.getUTCMinutes();
function toChannel(r){
  const key = r.st + '|' + r.lang, st = SW_LIST.stations[r.st];
  let c = objs.get(key);
  if(!c){ c = { key, group:'SW', mode:'AM', rx:['auto'], source:window.LropNative ? 'UberSDR' : 'WebSDR', st:r.st, lang:r.lang,
                city:st.city, btn:st.city, station:st.name, world:st.name, itu:st.itu, name:st.city + ' · ' + st.name }; objs.set(key, c); }
  c.over = false;
  const slot = r.zone + r.time + r.f;
  if(c.slot !== slot) Object.assign(c, { slot, zone:r.zone, f:r.f, alt:r.alt, kw:r.kw, time:r.time, days:r.days });    // altă emisiune: frecvența ei
  c.band = (EIBI.bandOf(c.f) || {}).m;
  return c;
}
function refreshStations(now = new Date()){
  loadRows(now);
  const t = utc(now), seen = new Set();
  let live = rows.filter(r => inRow(r, t));
  soon = null;
  if(!live.length && rows.length){                                     // noaptea târziu: ce începe primul
    const wait = r => (r.s - t + 1440) % 1440, first = Math.min(...rows.map(wait));
    live = rows.filter(r => wait(r) === first); soon = live[0].s;
  }
  const on = clash(live.filter(r => { const k = r.st + r.lang; return !seen.has(k) && seen.add(k); }).map(toChannel), picked());
  const spoken = on.filter(c => !lang || c.lang === lang);
  langEmpty = !!lang && !spoken.length;
  stations = (langEmpty ? on : spoken).sort(order);
  const cur = curSw();
  if(cur && !on.includes(cur)) follow(cur, on);
  if(band === 'SW'){
    if(cur && R.S.feed === cur && cur.f !== R.S.freq && !cur.over){    // postul s-a mutat pe altă frecvență: mergem după el
      R.dlog(`SW: ${cur.station} trece pe ${cur.f} kHz`);
      R.S.feed = null; R.S.freq = cur.f; applyList(cur); R.save(); R.update();
    } else applyList();
  }
  if(DASH) DASH.update();
}
// Două posturi pe aceeași frecvență, în zone diferite: radioul le deosebește după frecvență, deci al doilea trece
// pe rezerva lui (sau lipsește cât ține suprapunerea). Cel ales (cur) are întâietate.
function clash(all, cur){
  const near = (a, b) => Math.abs(a - b) <= 2, out = [];
  for(const c of [...all].sort((a, b) => (b === cur) - (a === cur))){
    if(out.some(o => near(o.f, c.f))){
      if(!c.alt || out.some(o => near(o.f, c.alt))) continue;
      [c.f, c.alt] = [c.alt, c.f]; c.band = (EIBI.bandOf(c.f) || {}).m;
    }
    out.push(c);
  }
  return out;
}
/* ---------------- cât de bine s-a auzit ---------------- */
const hkey = c => `${c.st}|${c.zone}|${c.f}`;
const isWeak = c => { const h = heard[hkey(c)]; return !!h && h[0] < WEAK && Date.now() - h[1] < WEAK_DAYS * 864e5; };
let hear = { c:null, f:0, t:0, at:0, n:0, sum:0 };
function listen(c, snr, now = Date.now()){                              // de la afișaj, cât timp se aude un post
  if(!isSw(c) || snr == null || c.over) return;
  if(hear.c !== c || hear.f !== c.f || now - hear.at > 5000) hear = { c, f:c.f, t:now, at:now, n:0, sum:0 };
  hear.at = now;
  if(now - hear.t < 3000) return;                                       // întâi se așază acordul
  hear.n++; hear.sum += snr;
  if(now - hear.t < 13000) return;                                      // o notă la fiecare 10 s de ascultare
  heard[hkey(c)] = [Math.round(hear.sum / hear.n), now];
  Object.assign(hear, { t:now - 3000, n:0, sum:0 });
  const k = Object.keys(heard); if(k.length > 400) k.sort((a, b) => heard[a][1] - heard[b][1]).slice(0, 100).forEach(x => delete heard[x]);
  store.set('swheard', heard);
}
// pe zone, apoi după frecvență; cele slabe la urmă. Postul ales nu-și schimbă locul cât îl asculți.
const rank = c => (c !== picked() && isWeak(c) ? 100 : 0) + Object.keys(SW_LIST.zones).indexOf(c.zone);
const order = (a, b) => rank(a) - rank(b) || a.f - b.f;

// emisiunea ascultată s-a terminat: dacă pe aceeași frecvență a început alta, asta se aude (ca la orice radio)
function follow(cur, on){
  const next = soon == null && on.find(c => c.f === cur.f && c.zone === cur.zone);
  if(next && R.S.power){ R.S.feed = next; if(!stations.includes(next)) stations = [...stations, next].sort(order); }
  else cur.over = true;
}
/* CH / FEEDS ale radioului = posturile de acum (+ cel ascultat, chiar dacă s-a terminat) */
function applyList(keep){
  const S = R.S, cur = keep || (isSw(S.feed) ? S.feed : isSw(R.CH[S.ch]) ? R.CH[S.ch] : null);
  const l = [...stations];
  if(cur && S.power && !l.includes(cur)){ l.push(cur); l.sort(order); }
  if(!l.length) return;
  R.CH.length = 0; R.CH.push(...l);
  R.FEEDS.length = 0; R.FEEDS.push(...l);
  const i = l.indexOf(cur);
  S.ch = i >= 0 ? i : Math.max(0, Math.min(S.ch, l.length - 1));
  if(i < 0) S.freq = l[S.ch].f;
  playlist();
}
const playlist = () => { if(window.LROP_APP) LROP_APP.setPlaylist(R.FEEDS); };     // pentru notificarea aplicației
// ce urmează: pe aceeași frecvență sau același post în aceeași limbă (ce vine mai repede, în următoarele 12 ore)
function next(c, now = new Date()){
  const t = utc(now); let best = null;
  for(const r of rows){
    const d = (r.s - t + 1440) % 1440;
    if(!d || d > 720 || !(r.f === c.f && r.zone === c.zone || r.st === c.st && r.lang === c.lang)) continue;
    const rank = d * 10 + (r.f === c.f ? 0 : 1);
    if(!best || rank < best.rank) best = { rank, r };
  }
  return best && Object.assign({ station:SW_LIST.stations[best.r.st].name }, best.r);
}

/* ---------------- comutarea benzii ---------------- */
function remember(){
  const S = R.S;
  mem[band] = band === 'SW' ? { key:(R.CH[S.ch] || {}).key } : { ch:S.ch, freq:S.freq, chMode:S.chMode };
  store.set('bandmem', mem);
}
function setBand(b, initial){
  if(b === 'SW' && !stations.length) refreshStations();
  if(b === 'SW' && !stations.length){ R.flash('NICIUN POST SW'); return; }
  const S = R.S;
  if(!initial) remember();
  R.stopScan();
  band = b; store.set('band', b);
  CFG.bands.length = 0; CFG.bands.push(...(b === 'SW' ? [SWBAND] : AIR_BANDS));
  if(b === 'SW'){
    S.feed = null; S.chMode = true; S.ch = 0;
    const l = stations, want = l.find(c => mem.SW && c.key === mem.SW.key) || l.find(c => c.lang === 'E') || l[0];
    applyList(want);
    S.ch = R.CH.indexOf(want); S.freq = want.f; S.step = SWBAND.step;
  } else {
    R.CH.length = 0; R.CH.push(...AIR_CH);
    R.FEEDS.length = 0; R.FEEDS.push(...AIR_FEEDS);
    playlist();
    const m = mem.AIR;
    S.ch = Math.min(m ? m.ch : S.ch, R.CH.length - 1);
    S.chMode = m ? m.chMode : true;
    S.freq = m && !S.chMode ? m.freq : R.CH[S.ch].f;
  }
  S.band = -1;                 // update() recalculează banda și pasul
  S.feed = null;               // → retune pornește postul din noua bandă
  if(DASH) DASH.setBand(b);
  R.save(); R.update(); R.syncBtns();
  if(!initial) R.flash(b === 'SW' ? 'BAND SW' : 'BAND AIR');
  R.dlog('BAND ' + b);
}
function tuneTo(c){
  const S = R.S;
  if(S.lock){ R.flash('KEYS LOCKED'); return; }
  R.stopScan();
  if(!R.CH.includes(c)) return;
  S.ch = R.CH.indexOf(c); S.freq = c.f;
  R.save(); R.update();
  if(!S.power) R.flash('PWR = ON');
}
// a doua frecvență a aceleiași emisiuni
function swapAlt(c){
  if(!c || !c.alt) return;
  if(R.S.lock){ R.flash('KEYS LOCKED'); return; }
  R.stopScan();
  [c.f, c.alt] = [c.alt, c.f]; c.band = (EIBI.bandOf(c.f) || {}).m;
  stations = clash(stations, c).sort(order);
  R.S.feed = null; R.S.freq = c.f;
  applyList(c); R.save(); R.update();
  R.flash(`REZERVA ${c.f} KHZ`);
}
function nextLang(){
  const l = EIBI.LANGS, i = l.findIndex(x => x.id === lang);
  lang = l[(i + 1) % l.length].id; store.set('lang', lang);
  const S = R.S;
  if(S.power && isSw(S.feed) && lang && S.feed.lang !== lang){          // postul de acum nu e în limba asta
    refreshStations();
    if(!langEmpty){ R.stopScan(); S.feed = null; S.ch = 0; R.CH.length = 0; R.CH.push(stations[0]); S.freq = stations[0].f; applyList(stations[0]); R.save(); R.update(); }
  } else refreshStations();
  R.flash(`${langName()} ${langEmpty ? 0 : stations.length}`);
  R.dlog(`LIMBA ${lang || 'toate'}: ${langEmpty ? 0 : stations.length} posturi`);
}

/* ---------------- alegerea receptorului (BAND ținut apăsat) ---------------- */
const css = `
.rxbox{position:fixed;inset:0;z-index:50;display:none;flex-direction:column;background:rgba(10,8,4,.97);color:#ffb347;
  padding:calc(14px + env(safe-area-inset-top)) 12px calc(14px + env(safe-area-inset-bottom));font:600 15px/1.2 "Barlow Condensed"}
.rxbox.show{display:flex}
.rxbox .bar{display:flex;gap:8px;align-items:center;margin-bottom:8px;font:700 13px/1 "Barlow Condensed";letter-spacing:1.5px;color:#cfcfcf}
.rxbox .bar span{flex:1}
.rxbox button{border:none;border-radius:6px;padding:9px 12px;background:#3a3c41;color:#ffa53a;font:700 13px/1 "Barlow Condensed";letter-spacing:1px}
.rxbox .hint{color:#9a9ca1;font-weight:500;font-size:13px;margin-bottom:8px}
.rxbox ul{flex:1;margin:0;padding:0;list-style:none;overflow:auto}
.rxbox li{padding:9px 6px;border-bottom:1px solid #2a2218;display:flex;flex-direction:column;gap:3px}
.rxbox li small{color:#9a9ca1;font-weight:500}
.rxbox li.pin{color:#fff2dc;background:rgba(255,150,40,.12)}
.rxbox li.full{opacity:.55}
.rxbox .find{width:100%;box-sizing:border-box;margin-bottom:8px;padding:10px 12px;border:1px solid #6b4a1c;border-radius:6px;
  background:#120d06;color:#ffb347;font:700 17px/1.2 "Barlow Condensed";letter-spacing:.5px;outline:none}
.rxbox .find::placeholder{color:#7a5a30}
.rxbox .find:focus{border-color:#ff9a2a}
#pad .btn small b{color:#fff2dc;font-weight:700}`;
let box = null, query = '', pickZone = 'EU';
const norm = t => (t || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim();
const esc = t => String(t || '').replace(/&/g, '&amp;').replace(/</g, '&lt;');
function openPicker(){
  if(!box){
    box = document.createElement('div'); box.className = 'rxbox';
    box.innerHTML = `<div class="bar"><span></span><button data-a="auto">AUTOMAT</button><button data-a="close">ÎNCHIDE</button></div>
      <div class="hint">AUTOMAT = cele cu ✓, pe rând. Atinge altul ca să asculți zona asta de acolo.</div>
      <input class="find" type="search" placeholder="Caută (în engleză: Italy, Germany…)" autocomplete="off" autocapitalize="none" spellcheck="false" enterkeyhint="search"><ul></ul>`;
    document.body.appendChild(box);
    const find = box.querySelector('.find');
    find.addEventListener('input', () => { query = find.value; renderPicker(false); });
    find.addEventListener('keydown', e => { if(e.key === 'Enter') find.blur(); });
    box.addEventListener('click', e => {
      const a = e.target.closest('[data-a]')?.dataset.a, li = e.target.closest('li[data-id]');
      if(a === 'close') box.classList.remove('show');
      else if(a === 'auto') pin('');
      else if(li) pin(li.dataset.id);
    });
  }
  const c = picked(); pickZone = (c && c.zone) || 'EU';
  box.querySelector('.bar span').textContent = 'RECEPTOR · ' + SW_LIST.zones[pickZone];
  box.classList.add('show');
  renderPicker(true);
  N.loadReceivers();
}
function pin(id){
  N.pinReceiver(id, pickZone);
  box.classList.remove('show');
  R.flash(id ? 'RX FIXAT' : 'RX AUTOMAT');
  if(R.S.power && curSw()){ R.S.feed = null; R.update(); }              // reconectare pe noul receptor
}
function renderPicker(loading){
  if(!box) return;
  const q = norm(query);
  let l = []; try{ l = JSON.parse(N.receivers(pickZone)); }catch(e){}
  if(q) l = l.filter(r => norm(r.loc + ' ' + r.name).includes(q));
  box.querySelector('ul').innerHTML = l.map(r => { const full = r.max > 0 && r.free === 0;
    return `<li data-id="${String(r.id).replace(/"/g, '')}" class="${r.pinned ? 'pin' : ''}${full ? ' full' : ''}">${r.pinned ? '● ' : ''}${esc(r.name)}${r.main ? ' ✓' : ''}
    <small>${esc(r.loc)}${full ? ' · PLIN' : r.free >= 0 ? ` · ${r.free} locuri libere din ${r.max}` : ''} · ${r.km} km${r.snr > 0 ? ` · SNR ${r.snr} dB` : ''}</small></li>`; }).join('')
    + (loading ? '<li>Se încarcă lista…</li>' : l.length ? '' : `<li>Niciun receptor pentru „${esc(query)}”.</li>`);
}

/* ---------------- legături ---------------- */
function loadSchedule(){                                                // doar pentru când expiră lista scurtă
  let txt = ''; try{ txt = N.eibi(); }catch(e){}
  const use = t => { sched = EIBI.parse(t); refreshStations(); };
  if(txt || !window.LropNative){ use(txt); return Promise.resolve(); }
  return fetch('eibi.csv').then(r => r.ok ? r.arrayBuffer() : new ArrayBuffer(0)).then(b => use(new TextDecoder('windows-1252').decode(b))).catch(() => use(''));
}
function init(r){
  R = r;
  AIR_CH = [...R.CH]; AIR_FEEDS = [...R.FEEDS]; AIR_BANDS = [...CFG.bands];
  const st = document.createElement('style'); st.textContent = css; document.head.appendChild(st);
  DASH = window.LROP_DASH;
  DASH.init(R, API);
  return loadSchedule().then(() => {
    if(store.get('band', 'AIR') === 'SW' && stations.length) setBand('SW', true);
    else if(mem.AIR) setBand('AIR', true);
    R.dlog(`SW: ${rows.length} emisiuni în listă, ${soon == null ? stations.length : 0} acum`);
    setInterval(refreshStations, 20000);                               // emisiunile se schimbă la fix
    try{ N.refreshEibi(EIBI.season()); }catch(e){}
    addEventListener('visibilitychange', () => { if(document.hidden) remember(); else refreshStations(); });
  });
}
// ce îi trebuie afișajului (dash.js)
const API = {
  get band(){ return band; }, get lang(){ return lang; }, langName,
  get stations(){ return stations; }, get langEmpty(){ return langEmpty; }, get soon(){ return soon; },
  next, listen, isWeak, zoneName:z => SW_LIST.zones[z] || '', nextLang, tuneTo, swapAlt, openPicker,
  toggleBand(){ setBand(band === 'SW' ? 'AIR' : 'SW'); },
};
return {
  init,
  get band(){ return band; },
  show(b){ if(b !== band) setBand(b, true); },
  onUpdate(){ if(DASH) DASH.update(); },
  onNative(ev){
    if(ev.type === 'receivers') renderPicker(false);
    if(ev.type === 'eibi') loadSchedule();
  },
  back(){
    if(box && box.classList.contains('show')){ box.classList.remove('show'); return true; }
    return DASH ? DASH.back() : false;
  },
  // pentru teste
  _setBand: setBand, _stations: () => stations, _tuneTo: tuneTo, _refresh: refreshStations, _swapAlt: swapAlt, _next: next,
  _listen: listen, _isWeak: isWeak,
};
})();
