/* ================= AFIȘAJUL RADIOULUI (aplicația și site-ul, pe AIR și pe SW) =================
   În locul antenei, al butoanelor SQL/VOL, al scalei și al afișajului vechi: un afișaj mare, „negativ” –
   portocaliu (#FF7E00, ca iluminarea bordului BMW din anii '90) pe negru.
   - SW: frecvența, postul, limba, programul, ce urmează, țara, receptorul, rețeaua, S-metrul real, benzile.
     Butoane: PWR · LIGHT − / + · BAND / ◀ · SCAN · ▶ / LANG · LOCK.
   - AIR: frecvența, canalul, grupul, ora locului, sursa, informații, squelch, rețeaua, S-metrul, grupurile.
     Butoane: PWR (ținut = LOCK) · LIGHT − / + · BAND / ◀ · SCAN · ▶ / MON · CH/VFO · STEP.
   - Butoanele apasă butoanele radioului (același comportament).
   - LIGHT: 5 trepte de luminozitate pe tot radioul (ca reostatul de la bord), ținute minte.
   - BAND ținut = receptorul. Atingere pe ȚARA = frecvența de rezervă. Atingere pe rândul CH = lista; pe rândul de jos = banda / grupul.
   - Ține apăsat pe afișaj = jurnalul. Volumul: butoanele telefonului. */
window.LROP_DASH = (() => {
const N = window.LropNative || window.LROP_WEB;
const store = {
  get(k, d){ try{ const v = localStorage.getItem('lropm.' + k); return v == null ? d : JSON.parse(v); }catch(e){ return d; } },
  set(k, v){ try{ localStorage.setItem('lropm.' + k, JSON.stringify(v)); }catch(e){} },
};
const LIGHT = [.4, .52, .66, .82, 1];                 // treptele LIGHT (1…5)
let light = Math.max(1, Math.min(5, store.get('swLight', 5)));
let R = null, B = null, root = null, lcd = null, on = false, msg = null, msgT = null, lastFlash = null;
let list = null;                                      // lista posturilor (atingere pe CH)
const $ = s => root.querySelector(s);
const esc = t => String(t ?? '').replace(/[&<>]/g, c => ({ '&':'&amp;', '<':'&lt;', '>':'&gt;' })[c]);

const css = `
body.dash:not(.web) .radio > .top, body.dash .grille, body.dash .dial, body.dash .body > .bezel:not(.swb),
body.dash #pad, body.dash .brand .model{display:none!important}
.radio{transition:filter .25s}
.swd{display:none;flex:1;min-height:0;flex-direction:column;gap:12px}
body.dash .swd{display:flex}
.swled{width:9px;height:9px;border-radius:50%;background:#2a1a0a;box-shadow:0 0 0 1px #000;align-self:center;display:none}
body.dash:not(.web) .swled{display:block}      /* pe site rămân antena, SQL și VOL, cu ledul lor */
body.dash.web .rxbox .find{display:none}
.swled.on{background:#FF7E00;box-shadow:0 0 9px #FF7E00}
.swb{flex:1;min-height:0;display:flex}
.swl{--g:#FF7E00;position:relative;flex:1;min-height:0;display:flex;flex-direction:column;justify-content:space-between;
  border-radius:7px;padding:9px 11px;background:#050302;overflow:hidden;color:var(--g);touch-action:pan-y;
  box-shadow:inset 0 0 0 1px #160b03,inset 0 6px 14px rgba(0,0,0,.9)}
.swl .glass{position:absolute;inset:0;pointer-events:none;background:linear-gradient(165deg,rgba(255,255,255,.07),rgba(255,255,255,0) 35%)}
.swl .t{text-shadow:0 0 1px #ffb060,0 0 7px rgba(255,126,0,.45)}
.swl.off .t,.swl.off .seg.on{opacity:.12;text-shadow:none;filter:none}
.swl .g{color:rgba(255,126,0,.13);text-shadow:none}
.swl .inds{display:flex;gap:7px;font:700 12px/1 "Barlow Condensed";letter-spacing:.6px;align-items:center}
.swl .inds .box{background:var(--g);color:#050302;padding:1px 4px;border-radius:2px;text-shadow:none}
.swl .inds .box.g{background:rgba(255,126,0,.13);color:#050302}
.swl .inds .r{margin-left:auto}
.swl .fq{display:flex;align-items:flex-end;justify-content:flex-end;gap:6px;height:56px;margin-top:4px}
.swl .fq .dg{display:flex;height:56px}
.swl .fq svg{height:56px;width:auto;transform:skewX(-7deg)}
.swl .fq .u{font:700 15px/1 "Barlow Condensed";letter-spacing:1px;padding-bottom:5px;width:38px}
.swl .fq .u b{display:block;font-size:22px;margin-top:2px}
.swl .seg{fill:rgba(255,126,0,.09)} .swl .seg.on{fill:var(--g);filter:drop-shadow(0 0 3px rgba(255,126,0,.7))}
.swl .ch{display:flex;gap:8px;align-items:baseline;cursor:pointer}
.swl .ch .tag{font:700 13px/1 "Barlow Condensed";letter-spacing:1px}
.swl .ch .n{font:700 26px/1 "Barlow Condensed";flex:none}
.swl .dm{font:27px/1 "VT323",monospace;letter-spacing:1px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;text-transform:uppercase}
.swl .dm.s{font-size:22px;margin-top:2px}
.swl .hr{height:1px;background:rgba(255,126,0,.18);margin:4px 0;flex:none}
.swl .kv{display:grid;grid-template-columns:auto 1fr;column-gap:8px;row-gap:3px;align-items:baseline}
.swl .kv .k{font:700 11px/1 "Barlow Condensed";letter-spacing:1.2px;opacity:.75}
.swl .kv .v{font:21px/1 "VT323",monospace;letter-spacing:.5px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;text-transform:uppercase}
.swl .kv .v.wrap{white-space:normal;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;line-height:1.05}
.swl .scale{position:relative;height:12px;font:700 11px/1 "Barlow Condensed"}
.swl .scale span{position:absolute;transform:translateX(-50%)}
.swl .bars{display:flex;gap:2px;height:12px;margin-top:2px}
.swl .bars i{flex:1;height:100%;background:rgba(255,126,0,.10)}
.swl .bars i.on{background:var(--g);box-shadow:0 0 5px rgba(255,126,0,.6)}
.swl .bars i.hot.on{background:#ff4a00}
.swl .sig{display:flex;justify-content:space-between;font:20px/1 "VT323",monospace;margin-top:3px}
.swl .mini{display:flex;cursor:pointer}
.swl .mini div{flex:1;text-align:center;font:700 13px/1 "Barlow Condensed";padding:3px 0 2px;border-left:1px solid rgba(255,126,0,.18)}
.swl .mini div:first-child{border-left:none}
.swl .mini div i{display:block;font:15px/1 "VT323";letter-spacing:1px;height:13px;font-style:normal}
.swl .mini div.cur{background:var(--g);color:#050302;text-shadow:none;border-radius:2px}
.swl.off .mini div.cur{background:rgba(255,126,0,.12);color:transparent}
.swl .msg{font:22px/1 "VT323",monospace;text-align:center;padding:3px 0;border:1px solid rgba(255,126,0,.35);border-radius:3px;
  white-space:nowrap;overflow:hidden;text-transform:uppercase}
.swl .msg:empty{visibility:hidden}
.rxbox li.zn{color:#050302;background:#FF7E00;font:700 13px/1 "Barlow Condensed";letter-spacing:1.5px;padding:5px 6px;border:none;position:sticky;top:0}
.swp{display:grid;grid-template-columns:repeat(6,1fr);gap:10px;flex:none}
.swp .btn{grid-column:span 2}
.swp .btn.wide{grid-column:span 3}
.swp .btn{height:48px}
.swp .btn small b{color:#fff2dc;font-weight:700}
.swp .light{flex-direction:row;gap:0;padding:0}
.swp .light span{flex:1;align-self:stretch;display:flex;align-items:center;justify-content:center;padding-top:6px;font-size:22px;color:var(--amber)}
.swp .light span+span{border-left:1px solid #17181b}
.swp .light b{position:absolute;top:5px;left:0;right:0;text-align:center;font:600 9px/1 "Barlow Condensed";letter-spacing:1.5px;color:#9a9ca1;pointer-events:none}
.swp .light em{position:absolute;bottom:6px;left:0;right:0;display:flex;justify-content:center;gap:2px;pointer-events:none}
.swp .light em i{width:7px;height:3px;background:#55575c}
.swp .light em i.on{background:var(--amber)}
@media (max-height:640px){ .swp .btn{height:42px} .swl .fq,.swl .fq .dg,.swl .fq svg{height:46px} .swl .kv .v{font-size:19px} .swl .dm{font-size:23px} }`;

/* ---------------- 7 segmente (aceleași forme ca afișajul radioului) ---------------- */
const Hs = (x1, x2, y) => `${x1},${y} ${x1+5},${y-5} ${x2-5},${y-5} ${x2},${y} ${x2-5},${y+5} ${x1+5},${y+5}`;
const Vs = (x, y1, y2) => `${x},${y1} ${x+5},${y1+5} ${x+5},${y2-5} ${x},${y2} ${x-5},${y2-5} ${x-5},${y1+5}`;
const SEGS = { a:Hs(9,51,6), b:Vs(54,9,48), c:Vs(54,52,91), d:Hs(9,51,94), e:Vs(6,52,91), f:Vs(6,9,48), g:Hs(9,51,50) };
const MAP = { '0':'abcdef','1':'bc','2':'abdeg','3':'abcdg','4':'bcfg','5':'acdfg','6':'acdefg','7':'abc','8':'abcdefg','9':'abcdfg',' ':'' };
function digit(ch, dp){
  const lit = MAP[ch] ?? '';
  let s = `<svg viewBox="0 0 72 100">`;
  for(const k in SEGS) s += `<polygon class="seg${lit.includes(k) ? ' on' : ''}" points="${SEGS[k]}"/>`;
  return s + `<circle class="seg${dp ? ' on' : ''}" cx="66" cy="94" r="5"/></svg>`;
}
// 119.415 / 9.610 MHz: 3 cifre de MHz + 3 de kHz, punctul după MHz
const freqDigits = f => { const m = String(Math.floor(f / 1000)).padStart(3, ' '), k = String(f % 1000).padStart(3, '0');
  return [...m].map((c, i) => digit(c, i === 2)).join('') + [...k].map(c => digit(c, false)).join(''); };

/* ---------------- texte ---------------- */
const BANDS = () => EIBI.BANDS;
const LANG = { E:'ENGLEZĂ', F:'FRANCEZĂ', D:'GERMANĂ', I:'ITALIANĂ', S:'SPANIOLĂ', RO:'ROMÂNĂ', R:'RUSĂ', A:'ARABĂ', M:'CHINEZĂ',
  C:'CHINEZĂ', J:'JAPONEZĂ', K:'COREEANĂ', P:'PORTUGHEZĂ', TU:'TURCĂ', FS:'PERSANĂ', HI:'HINDI', VN:'VIETNAMEZĂ', TB:'TIBETANĂ',
  UI:'UIGURĂ', BE:'BENGALEZĂ', UR:'URDU', PS:'PAȘTUNĂ', DR:'DARI', SWA:'SWAHILI', HA:'HAUSA', AM:'MIN NAN', AH:'AMHARICĂ', UK:'UCRAINEANĂ',
  BU:'BULGARĂ', HR:'CROATĂ', ARO:'AROMÂNĂ', SR:'SÂRBĂ', HU:'MAGHIARĂ', CZ:'CEHĂ', SK:'SLOVACĂ', PO:'POLONĂ', EO:'ESPERANTO', IN:'INDONEZIANĂ', TH:'THAI',
  L:'LATINĂ', VAR:'MAI MULTE', CA:'CANTONEZĂ', KH:'KHMERĂ', BM:'BIRMANĂ', MO:'MONGOLĂ', AR:'ARMEANĂ', GR:'GREACĂ', AL:'ALBANEZĂ', TAM:'TAMILĂ', TAG:'FILIPINEZĂ', TT:'TĂTARĂ' };
const langTxt = l => (l || '').split(/[,\/ ;+]+/).filter(Boolean).map(x => LANG[x] || x).join(', ') || '?';
// EiBi e în UTC; pe afișaj ora telefonului (ca ceasul de sus)
const hm = s => { const d = new Date(); d.setUTCHours(+s.slice(0, 2), +s.slice(2, 4), 0, 0);
  return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0'); };
const DAYS = { mo:'LU', tu:'MA', we:'MI', th:'JO', fr:'VI', sa:'SÂ', su:'DU' };
const daysTxt = d => { d = (d || '').trim(); if(!d || /^daily$/i.test(d)) return 'ZILNIC';
  if(/^[1-7]+$/.test(d)) return [...d].map(n => Object.values(DAYS)[n - 1]).join(',');
  return d.toLowerCase().replace(/mo|tu|we|th|fr|sa|su/g, x => DAYS[x]).toUpperCase(); };
const minTxt = m => hm(String(Math.floor(m / 60) % 24).padStart(2, '0') + String(m % 60).padStart(2, '0'));
const WEAK_DB = 12;                                   // sub atât peste zgomot, vocea se pierde în fâșâit
let weakAt = 0;
const progTxt = c => { const m = /^(\d{4})-(\d{4})$/.exec(c.time || ''); const all = m && (m[1] === m[2] || (m[1] === '0000' && m[2] === '2400'));
  return (all ? 'NON-STOP' : m ? hm(m[1]) + '–' + hm(m[2]) : '?') + ' · ' + daysTxt(c.days); };
const sUnits = d => d == null ? '—' : d <= -73 ? 'S' + Math.max(0, Math.min(9, Math.round((d + 127) / 6))) : 'S9+' + Math.round((d + 73) / 10) * 10;
const json = (fn, d) => { try{ return JSON.parse(fn()); }catch(e){ return d; } };
const SC = [['S1',0],['3',2],['5',4],['7',6],['9',8.5],['+20',11],['+40',13],['+60',15.2]];

/* ---------------- construcția ---------------- */
// rândurile de informații, pe bandă
const ROWS = {
  SW:  [['lang', 'LIMBĂ'], ['prog', 'PROGRAM'], ['next', 'URMEAZĂ'], ['country', 'ȚARA'], ['rx', 'RECEPTOR'], ['net', 'REȚEA']],
  AIR: [['tz', 'ORA LOC'], ['src', 'SURSA'], ['info', 'INFO'], ['sql', 'SQUELCH'], ['net', 'REȚEA']],
};
function build(){
  const st = document.createElement('style'); st.textContent = css; document.head.appendChild(st);
  const body = document.querySelector('.radio .body'), brand = body.querySelector('.brand');
  const led = document.createElement('span'); led.className = 'swled'; brand.appendChild(led);
  root = document.createElement('div'); root.className = 'swd';
  root.innerHTML = `<div class="bezel swb"><div class="swl off">
      <div class="inds t"></div>
      <div class="fq"><div class="dg"></div><div class="u t">MHZ<b></b></div></div>
      <div><div class="ch t" data-a="list"><span class="tag">CH</span><span class="n"></span><span class="dm city"></span></div>
      <div class="dm s st t"></div></div>
      <div class="hr"></div>
      <div class="kv t"></div>
      <div class="hr"></div>
      <div><div class="scale t">${SC.map(([l, p]) => `<span style="left:${(p + .5) / 16 * 100}%">${l}</span>`).join('')}</div>
      <div class="bars">${[...Array(16)].map((_, i) => `<i class="${i >= 9 ? 'hot' : ''}"></i>`).join('')}</div>
      <div class="sig t"><span class="dbm"></span><span class="snr"></span></div></div>
      <div class="mini t" data-a="band"></div>
      <div class="msg t"></div>
      <div class="glass"></div>
    </div></div>
    <div class="swp"></div>`;
  brand.after(root);
  lcd = $('.swl');
  lcd.addEventListener('click', e => {
    const a = e.target.closest('[data-a]')?.dataset.a;
    if(a === 'list') openList();
    if(a === 'band') bandTap(e);
    if(band === 'SW' && e.target.closest('[data-k="country"]')) B.swapAlt(R.S.feed || R.CH[R.S.ch]);
  });
  // ține apăsat pe afișaj = jurnalul (ca pe afișajul radioului)
  let lp = null, x0 = 0, y0 = 0;
  lcd.addEventListener('pointerdown', e => { x0 = e.clientX; y0 = e.clientY; clearTimeout(lp); lp = setTimeout(showLog, 900); });
  lcd.addEventListener('pointermove', e => { if(Math.hypot(e.clientX - x0, e.clientY - y0) > 12) clearTimeout(lp); });
  ['pointerup', 'pointercancel', 'pointerleave'].forEach(ev => lcd.addEventListener(ev, () => clearTimeout(lp)));
  lcd.addEventListener('contextmenu', e => e.preventDefault());
  setInterval(() => { if(on) update(); }, 500);       // S-metrul, ora, receptorul
}
function showLog(){
  const box = document.getElementById('logbox'), txt = document.getElementById('logText');
  if(!box) return;
  txt.textContent = (store.get('log', []) || []).slice().reverse().join('\n') || '(gol)';
  box.classList.add('show');
}
let band = 'AIR';
function setBand(b){
  band = b;
  if(!root) return;
  root.querySelector('.kv').innerHTML = ROWS[b].map(([k, l]) => `<span class="k">${l}</span><span class="v${k === 'info' ? ' wrap' : ''}" data-k="${k}"></span>`).join('');
  buildPad();
  if(list) list.classList.remove('show');
  update();
}

/* ---------------- butoanele ---------------- */
const orig = label => [...document.querySelectorAll('#pad .btn')].find(b => b.getAttribute('aria-label') === label);
const H = {
  LIGHT:{ t:'LUMINĂ', d:'− / + : luminozitatea întregului radio, în 5 trepte (ca reostatul de la bord). Se ține minte.' },
  LANG:{ t:'LIMBA', d:'Doar posturile care vorbesc acum: TOATE → ROMÂNĂ → ENGLEZĂ → FRANCEZĂ → ITALIANĂ → GERMANĂ → SPANIOLĂ.' },
  BAND:{ t:'BANDA', d:'AIR ⇄ SW. Ține apăsat = alegi receptorul pentru unde scurte (sau AUTOMAT).' },
  PWR:{ t:'PORNIRE / OPRIRE', d:'Pornește / oprește radioul (pe pauză: pornește din nou sunetul). Ținut apăsat = LOCK, blochează tastele.' },
};
const btns = {};
function buildPad(){
  const pad = $('.swp'); pad.innerHTML = '';
  const mk = (html, cls, label) => { const b = document.createElement('button'); b.className = 'btn ' + (cls || ''); b.innerHTML = html; b.setAttribute('aria-label', label); pad.appendChild(b); return b; };
  // același comportament ca butoanele radioului: le apăsăm pe ele
  const relay = (b, label) => { b.addEventListener('click', () => orig(label)?.click()); HELP.attach(b, orig(label)?._help); };
  const pwr = mk('PWR', 'pwr', 'PWR');
  const lt = mk('<b>LIGHT</b><span data-d="-1">−</span><span data-d="1">+</span><em></em>', 'light', 'LIGHT');
  const bnd = mk('BAND<small></small>', '', 'BAND');
  const prev = mk('◀', 'arrow', 'Înapoi'), scan = mk('SCAN', '', 'SCAN'), next = mk('▶', 'arrow', 'Înainte');
  relay(scan, 'SCAN');
  if(band === 'SW'){
    const lang = mk('LANG<small></small>', 'wide', 'LANG'), lock = mk('LOCK', 'wide', 'LOCK');
    lang.addEventListener('click', () => B.nextLang()); HELP.attach(lang, H.LANG);
    relay(lock, 'LOCK');
    relay(pwr, 'PWR');
    Object.assign(btns, { lang, lock, mon:null, mode:null, step:null });
  } else {
    const mon = mk('MON<small>SQL OPEN</small>', '', 'MON'), mode = mk('CH/VFO<small>MODE</small>', '', 'CH/VFO'), step = mk('STEP<small></small>', '', 'STEP');
    relay(mon, 'MON'); relay(mode, 'CH/VFO'); relay(step, 'STEP');
    // PWR: atingere = pornire / oprire, ținut = LOCK
    let t = null, long = false;
    pwr.addEventListener('pointerdown', () => { long = false; clearTimeout(t); t = setTimeout(() => { long = true; orig('LOCK')?.click(); if(navigator.vibrate) try{ navigator.vibrate(15); }catch(_){} }, 650); });
    ['pointerup', 'pointerleave', 'pointercancel'].forEach(e => pwr.addEventListener(e, () => clearTimeout(t)));
    pwr.addEventListener('contextmenu', e => e.preventDefault());
    pwr.addEventListener('click', () => { if(!long) orig('PWR')?.click(); });
    HELP.attach(pwr, H.PWR, { touch:false });
    Object.assign(btns, { lang:null, lock:null, mon, mode, step });
  }
  for(const [b, label] of [[prev, 'Înapoi'], [next, 'Înainte']]){           // ținut apăsat = derulare
    let rep = null, delay = null;
    const stop = () => { clearTimeout(delay); clearInterval(rep); };
    b.addEventListener('pointerdown', e => { e.preventDefault(); orig(label)?.click(); delay = setTimeout(() => rep = setInterval(() => orig(label)?.click(), 90), 400); });
    ['pointerup', 'pointerleave', 'pointercancel'].forEach(ev => b.addEventListener(ev, stop));
    b.addEventListener('click', e => { if(e.detail === 0) orig(label)?.click(); });
  }
  lt.addEventListener('click', e => { const d = +(e.target.closest('[data-d]')?.dataset.d || 0); if(d) setLight(light + d); });
  HELP.attach(lt, H.LIGHT);
  // BAND: atingere = AIR ⇄ SW, ținut = receptorul
  let lp = null, long = false;
  bnd.addEventListener('pointerdown', () => { long = false; clearTimeout(lp); lp = setTimeout(() => { long = true; B.openPicker(); }, 650); });
  ['pointerup', 'pointerleave', 'pointercancel'].forEach(e => bnd.addEventListener(e, () => clearTimeout(lp)));
  bnd.addEventListener('contextmenu', e => e.preventDefault());
  bnd.addEventListener('click', () => { if(!long) B.toggleBand(); });
  HELP.attach(bnd, H.BAND, { touch:false });
  Object.assign(btns, { pwr, lt, scan, bnd });
}
function setLight(v){
  light = Math.max(1, Math.min(5, v)); store.set('swLight', light);
  applyLight();
  R.flash('LIGHT ' + light + '/5');
}
// tot radioul (carcasă, butoane, afișaj, LED-uri), ca reostatul de la bord
const applyLight = () => { const r = document.querySelector('.radio'); if(r) r.style.filter = light < 5 ? `brightness(${LIGHT[light - 1]})` : ''; };

/* ---------------- lista (atingere pe CH) ---------------- */
const itemName = c => band === 'SW' ? `${esc(c.city)} · ${esc(c.world || c.station)}` : esc(c.name);
const itemSub = c => band === 'SW'
  ? `${esc(langTxt(c.lang))} · ${(c.f / 1000).toFixed(3)} MHz · ${c.over ? 'S-A TERMINAT' : progTxt(c)}${c.kw ? ` · ${c.kw} kW` : ''}`
  : `${(c.f / 1000).toFixed(3)} MHz · ${esc(groupName(c.group))}`;
function openList(){
  if(!list){
    list = document.createElement('div'); list.className = 'rxbox';
    list.innerHTML = `<div class="bar"><span></span><button data-a="close">ÎNCHIDE</button></div><ul></ul>`;
    document.body.appendChild(list);
    list.addEventListener('click', e => {
      if(e.target.closest('[data-a="close"]')){ list.classList.remove('show'); return; }
      const li = e.target.closest('li[data-i]');
      if(li){ const c = R.CH[+li.dataset.i]; list.classList.remove('show'); if(c) B.tuneTo(c); }
    });
  }
  list.querySelector('.bar span').textContent = band === 'SW' ? B.soon != null ? `ÎNCEP LA ${minTxt(B.soon)}` : `POSTURI ACUM · ${B.langEmpty ? 'TOATE' : B.langName()}` : 'CANALE · AIR';
  const S = R.S, cur = S.feed || R.CH[S.ch];
  // pe SW: titlu la fiecare zonă (și la cele care s-au auzit slab)
  const head = c => band !== 'SW' ? '' : c !== cur && B.isWeak(c) ? 'S-AU AUZIT SLAB' : B.zoneName(c.zone);
  let last = '';
  list.querySelector('ul').innerHTML = R.CH.map((c, i) => { const h = head(c), t = h && h !== last ? `<li class="zn">${h}</li>` : ''; last = h; return t + `<li data-i="${i}" class="${cur === c ? 'pin' : ''}">${cur === c ? '● ' : ''}${itemName(c)}
    <small>${itemSub(c)}</small></li>`; }).join('') || '<li>Nimic acum.</li>';
  list.classList.add('show');
  list.querySelector('li.pin')?.scrollIntoView({ block:'center' });
}
// rândul de jos: benzile (SW) / grupurile de canale (AIR)
const GROUPS = () => (window.RADIO_CONFIG.groups || []).filter(g => R.CH.some(c => c.group === g.id));
const groupName = id => (GROUPS().find(g => g.id === id) || { name:id || '' }).name;
function bandTap(e){
  const el = e.target.closest('.mini > div'); if(!el) return;
  const m = el.dataset.m, cur = R.S.feed || R.CH[R.S.ch];
  const here = R.CH.filter(c => (band === 'SW' ? c.band : c.group) === m);
  if(!here.length){ R.flash('NIMIC PE ' + m + (band === 'SW' ? ' M' : '')); return; }
  const i = here.indexOf(cur);
  B.tuneTo(i >= 0 ? here[(i + 1) % here.length] : here[0]);        // a doua atingere pe același loc = următorul
}

/* ---------------- desenarea ---------------- */
const two = n => String(n).padStart(2, '0');
// ora locului (fusul canalului) și diferența față de București
function tzTxt(tz){
  if(!tz) return '—';
  try{
    const now = new Date();
    const mins = z => { const p = new Intl.DateTimeFormat('en-GB', { timeZone:z, hour:'2-digit', minute:'2-digit', hourCycle:'h23' }).formatToParts(now);
      return +p.find(x => x.type === 'hour').value * 60 + +p.find(x => x.type === 'minute').value; };
    const here = mins(tz), home = mins('Europe/Bucharest');
    let d = here - home; if(d > 720) d -= 1440; if(d < -720) d += 1440;
    const dh = d === 0 ? 'CA BUC' : `BUC ${d > 0 ? '+' : '−'}${Math.abs(d) % 60 ? (Math.abs(d) / 60).toFixed(1).replace('.', ',') : Math.abs(d) / 60}H`;
    return `${two(Math.floor(here / 60))}:${two(here % 60)} · ${dh}`;
  }catch(e){ return '—'; }
}
function update(){
  if(!on || !R) return;
  const S = R.S, L = S.L || {}, pw = S.power, sw = band === 'SW';
  const exact = R.CH.find(x => Math.abs(x.f - S.freq) <= 2);
  const c = S.feed || (S.chMode ? R.CH[S.ch] : exact) || null;
  lcd.classList.toggle('off', !pw);
  root.parentNode.querySelector('.swled')?.classList.toggle('on', pw);
  const live = pw && S.streamState === 'LIVE', rx = live && L.open && L.sig > 0;
  const now = new Date();
  const ind = sw ? [['SW', 1, 1], [(c && c.mode) || 'AM', pw], ['SCAN', S.scan], ['LOCK', S.lock], ['LIVE', live], ['RX', rx, 1]]
                 : [['AIR', 1, 1], [S.chMode ? 'CH' : 'VFO', pw, 1], [(c && c.mode) || 'AM', pw], ['SCAN', S.scan], ['MON', S.mon], ['LOCK', S.lock], ['LIVE', live], ['RX', rx, 1]];
  $('.inds').innerHTML = ind.map(([k, v, box]) => `<span class="${box ? 'box' : ''}${v && pw ? '' : ' g'}">${k}</span>`).join('')
    + `<span class="r">${two(now.getHours())}:${two(now.getMinutes())}</span>`;
  const f = S.freq || (c && c.f) || 0;
  if($('.dg').dataset.k !== String(f)){ $('.dg').innerHTML = freqDigits(f); $('.dg').dataset.k = String(f); }
  const bd = sw ? EIBI.bandOf(f) : null;
  $('.fq .u b').textContent = sw ? (bd ? bd.m + 'M' : '') : (f >= 30000 ? 'VHF' : 'HF');
  const kv = k => root.querySelector(`[data-k="${k}"]`), set = (k, t) => { const e = kv(k); if(e) e.textContent = t; };
  const nt = json(() => N.net(), {});
  set('net', nt.metered == null ? '—' : `${nt.metered ? 'DATE MOBILE' : 'WI-FI'} · BUFFER ${String((nt.bufferMs || 0) / 1000).replace('.', ',')} S`);
  let dbm = null;
  if(sw){
    $('.ch .tag').textContent = 'CH';
    $('.ch .n').textContent = R.CH.length ? two(S.ch + 1) + '/' + two(R.CH.length) : '--';
    $('.city').textContent = c ? c.city : '';
    $('.st').textContent = c ? (c.world || c.station || '') : '';
    set('lang', c ? langTxt(c.lang) : '');
    set('prog', c ? progTxt(c) : '');
    const nx = c && B.next(c, now);
    set('next', nx ? `${hm(nx.time)} ${langTxt(nx.lang)} · ${nx.f}${nx.station !== c.station ? ' · ' + nx.station : ''}` : '—');
    set('country', c ? `${EIBI.countryName(c.itu)}${c.kw ? ` · ${c.kw} KW` : ''}${c.alt ? ` · REZ ${c.alt}` : ''}` : '—');
    const ri = json(() => N.rxInfo(), {});
    set('rx', live && ri.name ? `${ri.role ? ri.role + ' · ' : ''}${ri.loc || ri.name}` : (pw ? 'SE CONECTEAZĂ · ' + B.zoneName(c && c.zone) : c ? B.zoneName(c.zone) : '—'));
    dbm = live ? R.sdrx.dbm : null;
  } else {
    $('.ch .tag').textContent = S.chMode ? 'CH' : 'VFO';
    $('.ch .n').textContent = S.chMode ? two(S.ch + 1) + '/' + two(R.CH.length) : String(S.step).padStart(2, ' ') + 'K';
    $('.city').textContent = c ? c.name : 'VFO';
    $('.st').textContent = c ? groupName(c.group) : `PAS ${S.step} KHZ`;
    set('tz', c ? tzTxt(c.tz) : '—');
    const kiwi = c && c.rx && R.isSdr(c);
    set('src', !c ? '—' : kiwi ? 'KIWISDR · ' + ((live && json(() => N.rxInfo(), {}).name) || '…') : c.url ? (c.source || 'STREAM') : 'LIVEATC · ' + (c.mount || ''));
    set('info', c && c.info ? c.info : '—');
    set('sql', S.mon ? 'DESCHIS (MON)' : Math.round(S.sql * 100) + ' %');
    if(kiwi && live) dbm = R.sdrx.dbm;
  }
  // S-metrul: nivelul real al receptorului (SDR) sau nivelul radioului (stream-uri)
  const lit = !pw ? 0 : dbm != null ? Math.round(SDR.meter(dbm, 8.5, 15.2, 16) * 16) : Math.round(Math.max(0, Math.min(1, S.level || 0)) * 16);
  root.querySelectorAll('.bars i').forEach((b, i) => b.classList.toggle('on', i < lit));
  $('.dbm').textContent = dbm != null ? `${sUnits(dbm)}  ${Math.round(dbm)} DBM` : (pw ? (live ? 'S' + Math.min(9, Math.round(lit / 16 * 10)) : (S.streamState || '').toUpperCase()) : '');
  const snr = sw && live ? R.sdrx.snr : null;
  if(snr != null && S.feed) B.listen(S.feed, snr);
  weakAt = snr != null && snr < WEAK_DB ? weakAt || Date.now() : 0;
  $('.snr').textContent = !sw ? (c && c.nominal ? 'FRECVENȚĂ ORIENTATIVĂ' : '') : snr != null ? `SNR ${Math.round(snr)} DB` : '';
  // rândul de jos: benzile (SW) sau grupurile (AIR); puncte = câte posturi / canale
  if(sw){
    const dots = m => { const n = R.CH.filter(x => x.band === m).length; return n ? '·'.repeat(Math.min(3, n)) : ''; };
    $('.mini').innerHTML = BANDS().map(b => `<div data-m="${b.m}" class="${bd && b.m === bd.m ? 'cur' : ''}"><i>${dots(b.m)}</i>${b.m}</div>`).join('');
  } else {
    const dots = id => '·'.repeat(Math.min(3, R.CH.filter(x => x.group === id).length));
    $('.mini').innerHTML = GROUPS().map(g => `<div data-m="${g.id}" class="${c && c.group === g.id ? 'cur' : ''}"><i>${dots(g.id)}</i>${g.id}</div>`).join('');
  }
  // mesajele radioului (R.flash) rămân 2,5 s pe rândul de jos
  if(S.flash && S.flash !== lastFlash){ msg = S.flash; clearTimeout(msgT); msgT = setTimeout(() => { msg = null; update(); }, 2500); }
  lastFlash = S.flash;
  const held = S.held ? 'PAUZĂ · PWR = PLAY' : '';
  const why = !sw ? '' : c && c.over ? 'EMISIUNEA S-A TERMINAT · ◀ ▶'
    : B.soon != null ? `NIMIC ACUM · ÎNCEPE LA ${minTxt(B.soon)}`
    : weakAt && Date.now() - weakAt > 6000 ? (c && c.alt ? `SEMNAL SLAB · REZERVA ${c.alt}` : 'SEMNAL SLAB')
    : B.langEmpty ? `NIMIC ÎN ${B.langName()} ACUM` : '';
  $('.msg').textContent = msg || held || why || (pw && S.streamState && !['LIVE', 'OFF'].includes(S.streamState) ? S.streamState + '…' : '');
  // butoanele
  btns.pwr.classList.toggle('on', pw); btns.pwr.classList.toggle('idle', !pw || S.held);
  btns.scan.classList.toggle('on', !!S.scan);
  btns.bnd.classList.toggle('on', sw);
  btns.bnd.querySelector('small').innerHTML = sw ? '<b>SW</b> · AIR' : '<b>AIR</b> · SW';
  if(btns.lock) btns.lock.classList.toggle('on', S.lock);
  if(btns.lang) btns.lang.querySelector('small').textContent = B.langName();
  if(btns.mon) btns.mon.classList.toggle('on', S.mon);
  if(btns.step) btns.step.querySelector('small').textContent = S.step + ' KHZ';
  btns.lt.querySelector('em').innerHTML = [...Array(5)].map((_, i) => `<i class="${i < light ? 'on' : ''}"></i>`).join('');
}

return {
  init(r, api){
    R = r; B = api; build();
    on = true; document.body.classList.add('dash'); document.body.classList.toggle('web', !window.LropNative);
    applyLight(); setBand(B.band);
  },
  setBand,
  update,
  back(){ if(list && list.classList.contains('show')){ list.classList.remove('show'); return true; } return false; },
};
})();
