/* ================= BAND: AIR ⇄ SW (doar în aplicație) =================
   - BAND comută între AIR (canalele de acum) și SW (unde scurte prin KiwiSDR). Pe ambele, afișajul și
     butoanele sunt cele din dash.js (portocaliu pe negru, LIGHT − / +).
   - SW = ce SE AUDE acum: candidații sunt toate emisiunile din programul EiBi în eter acum (fără utilitare,
     DRM, religioase; China doar CRI); aplicația le măsoară pe 6 receptoare fixe (EU, AF, AS, NA, SA, OC) și
     în listă rămân doar cele cu ≥ 15 dB undeva, fiecare pe receptorul pe care se aude cel mai bine (&z=AF…).
     Până la prima măsurătoare: posturile spre Europa, pe receptorul Europei. LANG filtrează după limbă.
   - ◀ ▶ și SCAN trec doar prin posturile aprinse (lista CH a radioului = posturile aprinse).
   - Pe scală rămân doar benzile și posturile care se aud acum.
   - Fiecare bandă își ține minte ultimul post.
   - Apăsare lungă pe BAND = alegi receptorul KiwiSDR (sau AUTOMAT).
   Lucrează pe interiorul radioului (R, dat de mobile.html prin LROP_APP.init). */
window.LROP_BAND = (() => {
document.write('<script src="dash.js"><\/script>');   // afișajul (AIR și SW; se încarcă imediat după band.js)
const N = window.LropNative, CFG = window.RADIO_CONFIG;
const SWBAND = { name:'SW', lo:5900, hi:17900, mode:'AM', step:5 };
const store = {
  get(k, d){ try{ const v = localStorage.getItem('lropm.' + k); return v == null ? d : JSON.parse(v); }catch(e){ return d; } },
  set(k, v){ try{ localStorage.setItem('lropm.' + k, JSON.stringify(v)); }catch(e){} },
};
let R = null, band = 'AIR';
let AIR_CH = [], AIR_FEEDS = [], AIR_BANDS = [];
let sched = [];                       // tot programul EiBi din benzile scalei
let onAir = [];                       // tot ce e în eter acum (candidații: se măsoară toți, pe 6 receptoare)
let stations = [];                    // ce arată radioul: câte UN post pe oraș (obiecte-canal, stabile între reîmprospătări)
const objs = new Map();               // cheie → obiect-canal (S.feed rămâne același obiect)
let measured = null;                  // ultima măsurătoare: { EU:{ name, loc, lv: Map f → dB }, AF:{…}, … } (null = încă nemăsurat)
const HEARD_DB = 15;                  // „se aude” = sună curat, nu doar se ghicește prin zgomot
const mem = store.get('bandmem', { AIR:null, SW:null });
const zone = 'WORLD'; let lang = store.get('lang', '');      // o singură regiune: WORLD
let langEmpty = false;                 // limba aleasă nu are nimic în eter acum (lista arată toate limbile)
const zoneName = () => 'WORLD';
const langName = () => (EIBI.LANGS.find(l => l.id === lang) || EIBI.LANGS[0]).name;
const nativeZone = () => 'EU';
const TIE_DB = 3;                     // la egalitate (±3 dB) rămâne receptorul Europei (sau cel de acum): fără reconectări degeaba

/* ---------------- lista de posturi SW ---------------- */
const key = e => e.f + '|' + e.station;
function toChannel(e){
  let c = objs.get(key(e));
  if(!c){
    c = { f:e.f, name:e.city + ' · ' + e.station, btn:e.city, city:e.city, station:e.station, group:'SW', mode:'AM',
          rx:['auto'], source:'KiwiSDR', band:e.band, lang:e.lang, target:e.target,
          info:`${e.station} (${e.itu}), ${e.f} kHz, banda de ${e.band} m – limba ${e.lang || '?'}, spre ${e.target || '?'}.` };
    objs.set(key(e), c);
  }
  return c;
}
// receptorul pe care se aude cel mai bine o frecvență: { hub, db } (EU / cel preferat câștigă la ±3 dB)
function bestHub(f, prefer){
  if(!measured) return { hub:'EU', db:null };
  let best = null;
  for(const [hub, m] of Object.entries(measured)){
    const db = m.lv.get(f); if(db == null) continue;
    if(!best || db > best.db) best = { hub, db };
  }
  if(!best) return { hub:'EU', db:null };
  for(const p of [prefer, 'EU']){
    const d = p && measured[p] && measured[p].lv.get(f);
    if(d != null && d >= best.db - TIE_DB) return { hub:p, db:d };
  }
  return best;
}
const heard = c => !!measured && c.db != null && c.db >= HEARD_DB;      // măsurat și auzit acum (pe receptorul lui)
// în lista radioului: până la prima măsurătoare posturile spre Europa, apoi doar ce se aude
const isLit = c => measured ? heard(c) : EIBI.forUs(c.target);
// banda care se aude mai bine din București la ora asta (seara/noaptea benzile joase, ziua cele înalte)
function bandRank(m){
  const h = (new Date().getUTCHours() + 2) % 24;                     // ora României (cu aproximație)
  const night = h >= 18 || h < 8;
  const order = night ? ['49','41','31','25','22','19','16'] : ['31','25','22','19','41','16','49'];
  return order.indexOf(m);
}
// dintr-un oraș (PEKIN are 10 frecvențe deodată) păstrăm una: cea care se aude cel mai tare,
// iar până la măsurătoare pe cea de pe banda potrivită orei. Postul ascultat nu se mută în timpul emisiunii.
function onePerCity(list){
  const cur = R && R.S.power ? R.S.feed : null;
  const lvl = c => c.db ?? -99;
  const better = (a, b) => lvl(a) !== lvl(b) ? lvl(a) > lvl(b) : bandRank(a.band) !== bandRank(b.band) ? bandRank(a.band) < bandRank(b.band) : a.f < b.f;
  const best = new Map();
  for(const c of list){
    const k = c.group || c.city;                                       // câte unul pe radiodifuzor / țară
    const o = best.get(k);
    if(o === cur) continue;
    if(!o || c === cur || better(c, o)) best.set(k, c);
  }
  return [...best.values()].sort((a, b) => a.f - b.f);
}
function refreshStations(){
  // c.hub: receptorul fix pe care se aude cel mai bine (&z=); postul ascultat acum își păstrează receptorul la egalitate
  const cur = R && R.S.power ? R.S.feed : null;
  onAir = EIBI.candidatesNow(sched, new Date()).map(e => {
    const c = toChannel(e), b = bestHub(e.f, c === cur ? c.hub : null);
    return Object.assign(c, { hub:b.hub, db:b.db, world:e.world, group:e.group, itu:e.itu, time:e.time, days:e.days, city:e.city });
  });
  const spoken = onAir.filter(c => EIBI.speaks(c.lang, lang));
  langEmpty = !!lang && !spoken.length;
  stations = onePerCity(langEmpty ? onAir : spoken);
  report();
  if(band === 'SW') applyList();
  drawDial();
  if(DASH) DASH.update();
}
/* CH / FEEDS ale radioului = posturile aprinse (+ cel ascultat acum, chiar dacă s-a stins) */
function swList(){
  const l = stations.filter(isLit);
  const cur = R.S.feed;
  if(cur && cur.group === 'SW' && !l.includes(cur)){ l.push(cur); l.sort((a, b) => a.f - b.f); }
  return l;
}
function applyList(){
  const l = swList();
  if(!l.length) return;
  const S = R.S, cur = S.feed || R.CH[S.ch];
  R.CH.length = 0; R.CH.push(...l);
  R.FEEDS.length = 0; R.FEEDS.push(...l);
  const i = l.indexOf(cur);
  S.ch = i >= 0 ? i : Math.max(0, Math.min(S.ch, l.length - 1));
  LROP_APP.setPlaylist(R.FEEDS);
}

// spune nativului ce posturi să măsoare din spectru (doar cât timp suntem pe SW)
function report(){ try{ N.setSchedule(JSON.stringify([...new Set(onAir.map(c => c.f))]), band === 'SW'); }catch(e){} }

/* ---------------- comutarea benzii ---------------- */
function remember(){
  const S = R.S;
  mem[band] = band === 'SW' ? { freq:S.freq } : { ch:S.ch, freq:S.freq, chMode:S.chMode };
  store.set('bandmem', mem);
}
function setBand(b, initial){
  if(b === 'SW' && !sched.length){ R.flash('NO SW SCHEDULE'); return; }
  if(b === 'SW' && !stations.length){ R.flash('NIMIC ACUM PE SW'); return; }
  const S = R.S;
  if(!initial) remember();
  R.stopScan();
  band = b; store.set('band', b);
  CFG.bands.length = 0; CFG.bands.push(...(b === 'SW' ? [SWBAND] : AIR_BANDS));
  if(b === 'SW'){
    applyList();
    const m = mem.SW, l = R.CH;
    const want = m && m.freq ? l.reduce((best, c) => Math.abs(c.f - m.freq) < Math.abs(best.f - m.freq) ? c : best, l[0]) : l[0];
    S.ch = l.indexOf(want); S.freq = want.f; S.step = SWBAND.step;
  } else {
    R.CH.length = 0; R.CH.push(...AIR_CH);
    R.FEEDS.length = 0; R.FEEDS.push(...AIR_FEEDS);
    LROP_APP.setPlaylist(R.FEEDS);
    const m = mem.AIR;
    S.ch = m ? Math.min(m.ch, R.CH.length - 1) : Math.min(S.ch, R.CH.length - 1);
    S.chMode = m ? m.chMode : true;
    S.freq = m && !S.chMode ? m.freq : R.CH[S.ch].f;
  }
  S.band = -1;                 // update() recalculează banda și pasul
  S.feed = null;               // → retune pornește postul din noua bandă
  showDial(b === 'SW' && !DASH);
  if(DASH) DASH.setBand(b);
  syncButton();
  report();
  R.save(); R.update(); R.syncBtns();
  if(!initial) R.flash(b === 'SW' ? 'BAND SW' : 'BAND AIR');
  R.dlog('BAND ' + b);
}

/* ---------------- butonul BAND (în locul lui LIGHT) ---------------- */
let bandBtn = null;
function buildButton(){
  const old = [...document.querySelectorAll('#pad .btn')].find(b => b.textContent.trim() === 'LIGHT');
  if(!old) return;
  bandBtn = old.cloneNode(false);                 // fără ascultătorii vechi (LIGHT, ajutor)
  bandBtn.setAttribute('aria-label', 'BAND');
  old.replaceWith(bandBtn);
  let lp = null, long = false;
  bandBtn.addEventListener('pointerdown', () => { long = false; clearTimeout(lp); lp = setTimeout(() => { long = true; openPicker(); }, 650); });
  ['pointerup', 'pointerleave', 'pointercancel'].forEach(e => bandBtn.addEventListener(e, () => clearTimeout(lp)));
  bandBtn.addEventListener('contextmenu', e => e.preventDefault());
  bandBtn.addEventListener('click', () => { if(long) return; setBand(band === 'SW' ? 'AIR' : 'SW'); });
  syncButton();
}
function syncButton(){
  if(!bandBtn) return;
  bandBtn.innerHTML = `BAND<small>${band === 'SW' ? '<b>SW</b> · AIR' : '<b>AIR</b> · SW'}</small>`;
  bandBtn.classList.toggle('on', band === 'SW');
}

/* ---------------- scala ---------------- */
const css = `
.dial{position:relative;flex:1;min-height:110px;display:none;flex-direction:column;justify-content:space-around;
  border-radius:12px;padding:6px 8px 6px 4px;overflow:hidden;
  background:linear-gradient(180deg,#1a130b,#120d07);box-shadow:0 0 0 2px #0c0c0e,0 2px 0 2px #2f3135,0 6px 14px rgba(0,0,0,.6) inset;
  touch-action:manipulation;cursor:pointer}
.dial.show{display:flex}
.dial.on{background:radial-gradient(ellipse at 50% 55%,#4a3014 0%,#2a1a0b 55%,#140d06 100%)}
.dial::after{content:"";position:absolute;inset:0;pointer-events:none;border-radius:12px;
  background:linear-gradient(170deg,rgba(255,255,255,.10),rgba(255,255,255,0) 38%)}
.drow{position:relative;display:flex;align-items:center;flex:1;min-height:14px}
.drow .bl{width:26px;flex:none;font:700 10px/1 "Barlow Condensed";letter-spacing:.5px;color:#7a5f3a;text-align:right;padding-right:5px}
.drow.cur .bl{color:#ffb347}
.drow .tr{position:relative;flex:1;height:100%;border-bottom:1px solid rgba(255,170,70,.16)}
.drow .tk{position:absolute;bottom:0;width:1px;height:4px;background:#6b5536;transform:translateX(-.5px)}
.drow .tk.lit{background:#ffb347;height:6px}
.drow .lb{position:absolute;bottom:4px;transform:translateX(-50%);white-space:nowrap;
  font:600 9.5px/1 "Barlow Condensed";letter-spacing:.3px;color:#6b5536;transition:color .4s,text-shadow .4s}
.drow .lb.lit{color:#ffc46b}
.dial.on .drow .lb.lit{text-shadow:0 0 6px rgba(255,150,40,.75)}
.dial:not(.on) .drow .lb.lit{color:#8a6d45}
.drow .lb.now{color:#fff3df!important}
.needle{position:absolute;top:3px;bottom:3px;width:2px;margin-left:-1px;border-radius:1px;background:#ff3b2f;
  box-shadow:0 0 6px rgba(255,60,40,.85);transition:left .6s cubic-bezier(.3,.7,.2,1);pointer-events:none;display:none}
.needle.show{display:block}
.dial .msg{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;font:20px/1 "VT323",monospace;color:#8a6d45;pointer-events:none}
.dial .msg.small{inset:auto 10px 4px auto;font-size:14px;color:#a07a45;animation:dialblink 1.2s steps(2) infinite}
@keyframes dialblink{50%{opacity:.35}}
#pad .btn small b{color:#fff2dc;font-weight:700}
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
.rxbox .find{width:100%;box-sizing:border-box;margin-bottom:8px;padding:10px 12px;border:1px solid #6b4a1c;border-radius:6px;
  background:#120d06;color:#ffb347;font:700 17px/1.2 "Barlow Condensed";letter-spacing:.5px;outline:none}
.rxbox .find::placeholder{color:#7a5a30}
.rxbox .find:focus{border-color:#ff9a2a}
.rxbox li.full{opacity:.55}`;

let dial = null, needle = null, rows = [], lastDraw = '';
function buildDial(){
  const st = document.createElement('style'); st.textContent = css; document.head.appendChild(st);
  const grille = document.querySelector('.grille');
  dial = document.createElement('div'); dial.className = 'dial'; dial.id = 'dial';
  dial.innerHTML = EIBI.BANDS.map(b => `<div class="drow" data-m="${b.m}"><span class="bl">${b.m}m</span><div class="tr"></div></div>`).join('')
                 + '<div class="needle"></div>';
  grille.after(dial);
  needle = dial.querySelector('.needle');
  rows = [...dial.querySelectorAll('.drow')].map((el, i) => ({ el, tr:el.querySelector('.tr'), b:EIBI.BANDS[i] }));
  dial.addEventListener('click', onDialTap);
  addEventListener('resize', () => drawDial());
}
function showDial(on){
  document.querySelector('.grille').style.display = on ? 'none' : '';
  dial.classList.toggle('show', on);
  if(on) drawDial();
}
const prio = c => (R.S.feed === c || (!R.S.feed && R.S.freq === c.f) ? 1000 : 0) + (heard(c) ? 100 : 0) + (measured ? (measured.get(c.f) || 0) : 0) + (/^[A-ZĂÂÎȘȚ ]+$/.test(c.city) ? 1 : 0);
function drawDial(){
  if(!dial || !dial.classList.contains('show')) return;
  const S = R.S;
  dial.classList.toggle('on', S.power);
  dial.querySelector('.msg')?.remove();
  const say = t => { const m = document.createElement('div'); m.className = 'msg' + (t.small ? ' small' : ''); m.textContent = t.text; dial.appendChild(m); };
  // pe scală: doar posturile care se aud acum (+ cel ascultat), doar pe benzile unde se aude ceva
  const shown = c => !measured || heard(c) || S.feed === c;
  if(!sched.length) say({ text:'FĂRĂ PROGRAM EiBi' });
  else if(langEmpty) say({ text:`NIMIC ÎN ${langName()} ACUM`, small:true });
  else if(!measured) say({ text:'MĂSOR BENZILE…', small:true });
  for(const r of rows) r.el.style.display = !measured || stations.some(c => c.band === r.b.m && shown(c)) ? '' : 'none';
  if(measured && stations.length && rows.every(r => r.el.style.display === 'none')) say({ text:'NU SE AUDE NIMIC ACUM' });
  for(const r of rows){
    if(r.el.style.display === 'none') continue;
    const w = r.tr.clientWidth || 300;
    const here = stations.filter(c => c.band === r.b.m && shown(c));
    const x = f => (f - r.b.lo) / (r.b.hi - r.b.lo) * w;
    let html = here.map(c => `<i class="tk${heard(c) ? ' lit' : ''}" style="left:${x(c.f).toFixed(1)}px"></i>`).join('');
    // etichetele: cele aprinse și cu semnal mai bun primele, fără să se suprapună;
    // când rândul e înalt (puține benzi deschise) se pun pe mai multe niveluri
    const levels = Math.max(1, Math.min(3, Math.floor(((r.tr.clientHeight || 14) - 4) / 12)));
    const placed = [...Array(levels)].map(() => []);
    for(const c of [...here].sort((a, b) => prio(b) - prio(a))){
      const cx = x(c.f), half = c.city.length * 2.55 + 3;
      const a = Math.max(half, Math.min(w - half, cx));
      // același oraș deja scris aproape (ex. PEKIN pe 5 frecvențe vecine): o singură etichetă, linioarele rămân
      if(c !== S.feed && placed.flat().some(([p, h, city]) => city === c.city && Math.abs(p - a) < 70)) continue;
      const lv = placed.findIndex(l => !l.some(([p, h]) => Math.abs(p - a) < h + half));
      if(lv < 0) continue;
      placed[lv].push([a, half, c.city]);
      const now = S.feed === c;
      html += `<span class="lb${heard(c) ? ' lit' : ''}${now ? ' now' : ''}" style="left:${a.toFixed(1)}px;bottom:${4 + lv * 12}px">${c.city}</span>`;
    }
    r.tr.innerHTML = html;
    r.el.classList.toggle('cur', S.freq >= r.b.lo && S.freq <= r.b.hi);
  }
  placeNeedle();
}
function placeNeedle(){
  const S = R.S, r = rows.find(r => S.freq >= r.b.lo && S.freq <= r.b.hi);
  needle.classList.toggle('show', !!r);
  if(!r) return;
  const d = dial.getBoundingClientRect(), t = r.tr.getBoundingClientRect();
  needle.style.left = (t.left - d.left + (S.freq - r.b.lo) / (r.b.hi - r.b.lo) * t.width).toFixed(1) + 'px';
}
function onDialTap(e){
  const r = rows.find(r => { const b = r.el.getBoundingClientRect(); return e.clientY >= b.top && e.clientY <= b.bottom; });
  if(!r) return;
  const t = r.tr.getBoundingClientRect();
  const f = r.b.lo + (e.clientX - t.left) / t.width * (r.b.hi - r.b.lo);
  const here = stations.filter(c => c.band === r.b.m);
  const pool = here.filter(isLit).length ? here.filter(isLit) : here;   // după măsurare: doar ce se aude
  if(!pool.length) return;
  tuneTo(pool.reduce((b, c) => Math.abs(c.f - f) < Math.abs(b.f - f) ? c : b));
}
function tuneTo(c){
  const S = R.S;
  if(R.S.lock) { R.flash('KEYS LOCKED'); return; }
  R.stopScan();
  if(!R.CH.includes(c)){ R.CH.push(c); R.CH.sort((a, b) => a.f - b.f); R.FEEDS.length = 0; R.FEEDS.push(...R.CH); LROP_APP.setPlaylist(R.FEEDS); }
  S.ch = R.CH.indexOf(c); S.freq = c.f;
  R.save(); R.update();
  if(!S.power) R.flash('PWR = ON');
}

/* ---------------- alegerea receptorului KiwiSDR ---------------- */
let box = null, query = '';
// căutarea: fără diacritice și majuscule; numele românești ale țărilor → cum apar în lista publică (engleză)
const norm = t => (t || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim();
const RO_EN = {
  'brazilia':'brazil|brasil', 'brazil':'brasil', 'germania':'germany', 'statele unite':'usa', 'sua':'usa', 'america':'usa', 'japonia':'japan',
  'africa de sud':'south africa', 'ungaria':'hungary', 'romania':'romania', 'franta':'france', 'italia':'italy',
  'spania':'spain', 'anglia':'england', 'marea britanie':'united kingdom', 'regatul unit':'united kingdom', 'olanda':'netherlands',
  'belgia':'belgium', 'elvetia':'switzerland', 'austria':'austria', 'polonia':'poland', 'cehia':'czech', 'slovacia':'slovakia',
  'grecia':'greece', 'turcia':'turkey', 'bulgaria':'bulgaria', 'serbia':'serbia', 'croatia':'croatia', 'slovenia':'slovenia',
  'suedia':'sweden', 'norvegia':'norway', 'finlanda':'finland', 'danemarca':'denmark', 'islanda':'iceland', 'irlanda':'ireland',
  'scotia':'scotland', 'portugalia':'portugal', 'rusia':'russia', 'ucraina':'ukraine', 'moldova':'moldova', 'lituania':'lithuania',
  'letonia':'latvia', 'estonia':'estonia', 'cipru':'cyprus', 'israel':'israel', 'egipt':'egypt', 'maroc':'morocco',
  'tunisia':'tunisia', 'kenya':'kenya', 'nigeria':'nigeria', 'india':'india', 'china':'china', 'coreea':'korea',
  'coreea de sud':'korea', 'taiwan':'taiwan', 'filipine':'philippines', 'indonezia':'indonesia', 'malaezia':'malaysia',
  'thailanda':'thailand', 'vietnam':'vietnam', 'singapore':'singapore', 'australia':'australia', 'noua zeelanda':'new zealand',
  'canada':'canada', 'mexic':'mexico', 'argentina':'argentina', 'chile':'chile', 'peru':'peru', 'columbia':'colombia',
  'venezuela':'venezuela', 'uruguay':'uruguay', 'paraguay':'paraguay', 'ecuador':'ecuador', 'bolivia':'bolivia', 'cuba':'cuba',
  'emiratele arabe':'uae', 'arabia saudita':'saudi', 'iordania':'jordan', 'kuweit':'kuwait', 'iran':'iran', 'pakistan':'pakistan',
  'kazahstan':'kazakhstan', 'georgia':'georgia', 'armenia':'armenia', 'azerbaidjan':'azerbaijan', 'insulele canare':'canary',
};
const matches = (r, q) => { const t = norm(r.loc + ' ' + r.name); return t.includes(q) || (RO_EN[q] || '').split('|').some(en => en && t.includes(en)); };
function openPicker(){
  if(!box){
    box = document.createElement('div'); box.className = 'rxbox';
    box.innerHTML = `<div class="bar"><span>RECEPTOR KIWISDR · SW și HF</span><button data-a="auto">AUTOMAT</button><button data-a="close">ÎNCHIDE</button></div>
      <div class="hint">AUTOMAT = fiecare post pe receptorul fix (EU, AF, AS, NA, SA, OC) pe care se aude cel mai bine, măsurat. Caută o țară sau atinge un receptor ca să-l fixezi tu.</div>
      <input class="find" type="search" placeholder="Caută țara sau orașul…" autocomplete="off" autocapitalize="none" spellcheck="false" enterkeyhint="search"><ul></ul>`;
    document.body.appendChild(box);
    const find = box.querySelector('.find');
    find.addEventListener('input', () => { query = find.value; renderPicker(false); });
    find.addEventListener('keydown', e => { if(e.key === 'Enter') find.blur(); });
    box.addEventListener('click', e => {
      const a = e.target.closest('[data-a]')?.dataset.a, li = e.target.closest('li[data-id]');
      if(a === 'close'){ box.classList.remove('show'); return; }
      if(a === 'auto') pin('');
      else if(li) pin(li.dataset.id);
    });
  }
  box.querySelector('.find').value = query;
  box.classList.add('show');
  renderPicker(true);
  N.loadReceivers();
}
function pin(id){
  N.pinReceiver(id);
  box.classList.remove('show');
  R.flash(id ? 'RX FIXAT' : 'RX AUTOMAT');
  const S = R.S;
  if(S.power && S.feed && R.isSdr(S.feed)){ S.feed = null; R.update(); }     // reconectare pe noul receptor
}
const esc = t => String(t || '').replace(/&/g, '&amp;').replace(/</g, '&lt;');
function renderPicker(loading){
  if(!box) return;
  const q = norm(query);
  let l = [];
  try{ l = JSON.parse(q && N.receiversAll ? N.receiversAll() : N.receivers()); }catch(e){}
  if(q) l = l.filter(r => matches(r, q));
  const ul = box.querySelector('ul');
  if(!l.length){ ul.innerHTML = `<li>${q ? (loading ? 'Se încarcă lista…' : 'Niciun receptor pentru „' + esc(query) + '”.') : (loading ? 'Se încarcă lista…' : 'Lista nu se poate încărca acum.')}</li>`; return; }
  ul.innerHTML = l.slice(0, 200).map(r => `<li data-id="${String(r.id).replace(/"/g, '')}" class="${r.pinned ? 'pin' : ''}${r.full ? ' full' : ''}">${r.pinned ? '● ' : ''}${esc(r.name)}${r.good ? ' ✓' : ''}
    <small>${r.loc && !norm(r.name).includes(norm(r.loc)) ? esc(r.loc) + ' · ' : ''}${r.full ? 'PLIN · ' : ''}${r.users}/${r.max} ascultători · ${r.km} km · SNR ${r.snr} dB</small></li>`).join('');
}

/* ---------------- măsurătoarea: ce se aude și de pe ce receptor ---------------- */
function applyMeasure(ev){
  if(!ev.hubs) return;                                                           // format vechi (un singur receptor)
  const m = {};
  for(const [hub, h] of Object.entries(ev.hubs))
    m[hub] = { name:h.name || '', loc:h.loc || '', lv:new Map(Object.entries(h.levels || {}).map(([f, v]) => [+f, v])) };
  if(!Object.keys(m).length) return;
  measured = m;
  refreshStations();
  const n = stations.filter(heard).length;
  // postul de acum nu se aude pe niciun receptor → trecem pe cel care se aude cel mai tare
  const cur = R.S.feed;
  if(band === 'SW' && n && (!cur || cur.group !== 'SW' || !heard(cur)) && !R.S.lock){
    const top = stations.filter(heard).reduce((a, c) => c.db > a.db ? c : a);
    R.stopScan(); R.S.feed = null; applyList();
    R.S.ch = R.CH.indexOf(top); R.S.freq = top.f;
    R.save(); R.update();
    R.dlog(`SPECTRU: ${top.city} ${top.f} kHz se aude cel mai bine (${top.hub} ${Math.round(top.db)} dB)`);
  }
  R.dlog(`SPECTRU: ${n} posturi se aud · ` + Object.entries(m).map(([h, x]) => `${h} ${[...x.lv.values()].filter(v => v >= HEARD_DB).length}`).join(' '));
}

/* ---------------- zona și limba (butoanele ZONE / LANG de pe afișajul SW) ---------------- */
function nextLang(){
  const l = EIBI.LANGS, i = l.findIndex(x => x.id === lang);
  lang = l[(i + 1) % l.length].id; store.set('lang', lang);
  refreshStations();
  if(!stations.includes(R.S.feed)) firstOfList();
  announce();
}
// după schimbarea zonei/limbii: primul post din listă (postul vechi nu mai e în ea)
function firstOfList(){
  const S = R.S;
  if(band !== 'SW') return;
  R.stopScan();
  S.feed = null; applyList();                                          // fără postul vechi în listă
  const l = R.CH;
  if(!l.length) return;
  S.ch = 0; S.freq = l[0].f;
  R.save(); R.update();
}
function announce(){
  const n = stations.filter(isLit).length;
  R.flash(`${langName()} ${langEmpty ? 0 : n}`);
  R.dlog(`LIMBA ${lang || 'toate'}: ${langEmpty ? 0 : n} posturi`);
  drawDial();
}

/* ---------------- program EiBi ---------------- */
async function loadSchedule(){
  let txt = '';
  try{ txt = N.eibi(); }catch(e){}                                   // descărcat de aplicație (mai nou)
  if(!txt){
    try{ const r = await fetch('eibi.csv'); if(r.ok) txt = new TextDecoder('windows-1252').decode(await r.arrayBuffer()); }catch(e){}   // copia din APK
  }
  sched = EIBI.parse(txt);
  R.dlog('EiBi: ' + sched.length + ' emisiuni pe 49–16 m');
  refreshStations();
}

/* ---------------- legături ---------------- */
function init(r){
  R = r;
  AIR_CH = [...R.CH]; AIR_FEEDS = [...R.FEEDS]; AIR_BANDS = [...CFG.bands];
  buildButton(); buildDial();
  DASH = window.LROP_DASH || null;
  if(DASH) DASH.init(R, API);
  try{ N.setZone(nativeZone()); }catch(e){}
  return loadSchedule().then(() => {
    try{ const m = N.lastMeasure && N.lastMeasure(); if(m) applyMeasure(JSON.parse(m)); }catch(e){}   // pagina reîncărcată
    if(store.get('band', 'AIR') === 'SW' && stations.length) setBand('SW', true);
    else if(mem.AIR){ setBand('AIR', true); }
    setInterval(refreshStations, 60000);                               // programul se schimbă la fix
    try{ N.refreshEibi(EIBI.season()); }catch(e){}
    addEventListener('visibilitychange', () => { if(document.hidden) remember(); });
  });
}

// ce îi trebuie afișajului (dash.js)
const API = {
  get band(){ return band; }, get zone(){ return zone; }, get lang(){ return lang; }, zoneName, langName,
  get stations(){ return stations; }, get sched(){ return sched; }, get measured(){ return measured; }, get langEmpty(){ return langEmpty; },
  heard, isLit, nextLang, tuneTo, openPicker,
  toggleBand(){ setBand(band === 'SW' ? 'AIR' : 'SW'); },
};
let DASH = null;

return {
  init,
  get band(){ return band; },
  onUpdate(){                                // la fiecare desenare a radioului: acul (și scala, dacă s-a schimbat postul)
    if(DASH){ DASH.update(); return; }
    if(band !== 'SW' || !dial) return;
    const k = (R.S.feed ? R.S.feed.f : 0) + '|' + R.S.power;
    if(k !== lastDraw){ lastDraw = k; drawDial(); } else placeNeedle();
  },
  onNative(ev){
    if(ev.type === 'receivers') renderPicker(false);
    if(ev.type === 'eibi') loadSchedule();
    if(ev.type === 'measure') applyMeasure(ev);
  },
  back(){
    if(box && box.classList.contains('show')){ box.classList.remove('show'); return true; }
    return DASH ? DASH.back() : false;
  },
  // pentru teste
  _setBand: setBand, _stations: () => stations, _tuneTo: tuneTo,
};
})();
