/* ================= AFIȘAJUL SW (doar în aplicație) =================
   Pe SW, în locul antenei, al butoanelor SQL/VOL, al scalei și al afișajului vechi: un afișaj mare,
   „negativ” – portocaliu (#FF7E00, ca iluminarea bordului BMW din anii '90) pe negru – cu frecvența pe
   7 segmente, postul, limba, programul, ce urmează, regiunea, receptorul, rețeaua, S-metrul și benzile.
   Butoane: PWR · LIGHT − / + · BAND / ◀ · SCAN · ▶ / ZONE · LANG · LOCK.
   - PWR, ◀ ▶, SCAN, LOCK apasă butoanele radioului (același comportament).
   - LIGHT: 5 trepte de luminozitate (ca reostatul de la bord), ținute minte.
   - ZONE / LANG: următoarea zonă / limbă. BAND ținut = receptorul KiwiSDR.
   - Atingere pe rândul CH = lista posturilor; pe benzile de jos = postul cel mai apropiat din bandă.
   - Ține apăsat pe afișaj = jurnalul. Volumul: butoanele telefonului.
   Pe AIR totul rămâne ca înainte. */
window.LROP_DASH = (() => {
const N = window.LropNative;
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
body.swmode .radio > .top, body.swmode .grille, body.swmode .dial, body.swmode .body > .bezel:not(.swb),
body.swmode #pad, body.swmode .brand .model{display:none!important}
.swd{display:none;flex:1;min-height:0;flex-direction:column;gap:12px}
body.swmode .swd{display:flex}
.swled{width:9px;height:9px;border-radius:50%;background:#2a1a0a;box-shadow:0 0 0 1px #000;align-self:center;display:none}
body.swmode .swled{display:block}
.swled.on{background:#FF7E00;box-shadow:0 0 9px #FF7E00}
.swb{flex:1;min-height:0;display:flex}
.swl{--g:#FF7E00;--b:1;position:relative;flex:1;min-height:0;display:flex;flex-direction:column;justify-content:space-between;
  border-radius:7px;padding:9px 11px;background:#050302;overflow:hidden;color:var(--g);touch-action:pan-y;
  box-shadow:inset 0 0 0 1px #160b03,inset 0 6px 14px rgba(0,0,0,.9);filter:brightness(var(--b));transition:filter .25s}
.swl .glass{position:absolute;inset:0;pointer-events:none;background:linear-gradient(165deg,rgba(255,255,255,.07),rgba(255,255,255,0) 35%)}
.swl .t{text-shadow:0 0 1px #ffb060,0 0 7px rgba(255,126,0,.45)}
.swl.off .t,.swl.off .seg.on{opacity:.12;text-shadow:none;filter:none}
.swl .g{color:rgba(255,126,0,.13);text-shadow:none}
.swl .inds{display:flex;gap:7px;font:700 12px/1 "Barlow Condensed";letter-spacing:.6px;align-items:center}
.swl .inds .box{background:var(--g);color:#050302;padding:1px 4px;border-radius:2px;text-shadow:none}
.swl .inds .box.g{background:rgba(255,126,0,.13);color:#050302}
.swl .inds .r{margin-left:auto}
.swl .fq{display:flex;align-items:flex-end;justify-content:flex-end;gap:6px;height:62px;margin-top:4px}
.swl .fq .dg{display:flex;height:62px}
.swl .fq svg{height:62px;width:auto;transform:skewX(-7deg)}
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
.swp{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;flex:none}
.swp .btn{height:48px}
.swp .btn small b{color:#fff2dc;font-weight:700}
.swp .light{flex-direction:row;gap:0;padding:0}
.swp .light span{flex:1;align-self:stretch;display:flex;align-items:center;justify-content:center;padding-top:6px;font-size:22px;color:var(--amber)}
.swp .light span+span{border-left:1px solid #17181b}
.swp .light b{position:absolute;top:5px;left:0;right:0;text-align:center;font:600 9px/1 "Barlow Condensed";letter-spacing:1.5px;color:#9a9ca1;pointer-events:none}
.swp .light em{position:absolute;bottom:6px;left:0;right:0;display:flex;justify-content:center;gap:2px;pointer-events:none}
.swp .light em i{width:7px;height:3px;background:#55575c}
.swp .light em i.on{background:var(--amber)}
@media (max-height:640px){ .swp .btn{height:42px} .swl .fq,.swl .fq .dg,.swl .fq svg{height:48px} .swl .kv .v{font-size:19px} .swl .dm{font-size:23px} }`;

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
// 15.580 / 9.610 MHz: 2 cifre de MHz + 3 de kHz, punctul după MHz
const freqDigits = f => { const m = String(Math.floor(f / 1000)).padStart(2, ' '), k = String(f % 1000).padStart(3, '0');
  return [...m].map((c, i) => digit(c, i === 1)).join('') + [...k].map(c => digit(c, false)).join(''); };

/* ---------------- texte ---------------- */
const BANDS = () => EIBI.BANDS;
const LANG = { E:'ENGLEZĂ', F:'FRANCEZĂ', D:'GERMANĂ', I:'ITALIANĂ', S:'SPANIOLĂ', RO:'ROMÂNĂ', R:'RUSĂ', A:'ARABĂ', M:'CHINEZĂ',
  C:'CHINEZĂ', J:'JAPONEZĂ', K:'COREEANĂ', P:'PORTUGHEZĂ', T:'TURCĂ', FS:'PERSANĂ', HI:'HINDI', VN:'VIETNAMEZĂ', TB:'TIBETANĂ',
  UI:'UIGURĂ', BE:'BENGALEZĂ', UR:'URDU', PS:'PAȘTUNĂ', DR:'DARI', SWA:'SWAHILI', HA:'HAUSA', AM:'AMHARICĂ', UK:'UCRAINEANĂ',
  BU:'BULGARĂ', SR:'SÂRBĂ', HU:'MAGHIARĂ', CZ:'CEHĂ', SK:'SLOVACĂ', PL:'POLONĂ', EO:'ESPERANTO', IN:'INDONEZIANĂ', TH:'THAI',
  L:'LATINĂ', VAR:'MAI MULTE', CA:'CANTONEZĂ', KH:'KHMERĂ', BM:'BIRMANĂ', MO:'MONGOLĂ', AR:'ARMEANĂ', GR:'GREACĂ', AL:'ALBANEZĂ' };
const langTxt = l => (l || '').split(/[,\/ ;+]+/).filter(Boolean).map(x => LANG[x] || x).join(', ') || '?';
const TGT = [ [/\bEu\b|CEu|EEu|SEu|WEu|NEu|MEu|\bROU|\bBal/, 'EUROPA'], [/\bME\b|IRN|IRQ|\bTUR/, 'ORIENTUL MIJLOCIU'], [/NAf/, 'AFRICA N.'],
  [/Af\b/, 'AFRICA'], [/\bFE\b|EAs|\bCHN|\bJ\b|\bKOR/, 'EXTREMUL ORIENT'], [/SEA/, 'ASIA SE'], [/SAs|\bIND|\bAFG|\bPAK/, 'ASIA S.'],
  [/CAs|\bAs\b/, 'ASIA'], [/NAm|\bUSA|\bCAN/, 'AM.NORD'], [/SAm|LAm|CAm|\bCUB/, 'AM.LATINĂ'], [/\bOc|\bAUS|\bNZL|\bPac/, 'OCEANIA'], [/Cau/, 'CAUCAZ'] ];
const tgtTxt = t => { const m = TGT.find(([re]) => re.test(t || '')); return m ? m[1] : (t || '?').toUpperCase(); };
// EiBi e în UTC; pe afișaj ora telefonului (ca ceasul de sus)
const hm = s => { const d = new Date(); d.setUTCHours(+s.slice(0, 2), +s.slice(2, 4), 0, 0);
  return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0'); };
const DAYS = { mo:'LU', tu:'MA', we:'MI', th:'JO', fr:'VI', sa:'SÂ', su:'DU' };
const daysTxt = d => { d = (d || '').trim(); if(!d || /^daily$/i.test(d)) return 'ZILNIC';
  if(/^[1-7]+$/.test(d)) return [...d].map(n => Object.values(DAYS)[n - 1]).join(',');
  return d.toLowerCase().replace(/mo|tu|we|th|fr|sa|su/g, x => DAYS[x]).toUpperCase(); };
const progTxt = c => { const m = /^(\d{4})-(\d{4})$/.exec(c.time || ''); return (m ? hm(m[1]) + '–' + hm(m[2]) : '?') + ' · ' + daysTxt(c.days); };
const sUnits = d => d == null ? '—' : d <= -73 ? 'S' + Math.max(0, Math.min(9, Math.round((d + 127) / 6))) : 'S9+' + Math.round((d + 73) / 10) * 10;
const json = (fn, d) => { try{ return JSON.parse(fn()); }catch(e){ return d; } };
const SC = [['S1',0],['3',2],['5',4],['7',6],['9',8.5],['+20',11],['+40',13],['+60',15.2]];

/* ---------------- construcția ---------------- */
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
      <div class="kv t">
        <span class="k">LIMBĂ</span><span class="v" data-k="lang"></span>
        <span class="k">PROGRAM</span><span class="v" data-k="prog"></span>
        <span class="k">URMEAZĂ</span><span class="v" data-k="next"></span>
        <span class="k">REGIUNE</span><span class="v" data-k="reg"></span>
        <span class="k">RECEPTOR</span><span class="v" data-k="rx"></span>
        <span class="k">REȚEA</span><span class="v" data-k="net"></span>
      </div>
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
  buildPad();
  lcd.addEventListener('click', e => {
    const a = e.target.closest('[data-a]')?.dataset.a;
    if(a === 'list') openList();
    if(a === 'band') bandTap(e);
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

/* ---------------- butoanele ---------------- */
const orig = label => [...document.querySelectorAll('#pad .btn')].find(b => b.getAttribute('aria-label') === label);
const H = {
  LIGHT:{ t:'LUMINĂ', d:'− / + : luminozitatea afișajului, în 5 trepte (ca reostatul de la bord). Se ține minte.' },
  ZONE:{ t:'ZONA', d:'Spre ce zonă emit posturile: EUROPA → WORLD (marii radiodifuzori) → AFRICA → ASIA → AM.NORD → AM.SUD → OCEANIA. Fiecare zonă are receptorul ei.' },
  LANG:{ t:'LIMBA', d:'Doar posturile care vorbesc acum: TOATE → ROMÂNĂ → ENGLEZĂ → FRANCEZĂ → ITALIANĂ → GERMANĂ → SPANIOLĂ.' },
  BAND:{ t:'BANDA', d:'AIR ⇄ SW. Ține apăsat = alegi receptorul KiwiSDR (sau AUTOMAT).' },
};
function buildPad(){
  const pad = $('.swp');
  const mk = (html, cls, label) => { const b = document.createElement('button'); b.className = 'btn ' + (cls || ''); b.innerHTML = html; b.setAttribute('aria-label', label); pad.appendChild(b); return b; };
  const pwr = mk('PWR', 'pwr', 'PWR');
  const lt = mk('<b>LIGHT</b><span data-d="-1">−</span><span data-d="1">+</span><em></em>', 'light', 'LIGHT');
  const band = mk('BAND<small><b>SW</b> · AIR</small>', 'on', 'BAND');
  const prev = mk('◀', 'arrow', 'Înapoi'), scan = mk('SCAN', '', 'SCAN'), next = mk('▶', 'arrow', 'Înainte');
  const zone = mk('ZONE<small></small>', '', 'ZONE'), lang = mk('LANG<small></small>', '', 'LANG'), lock = mk('LOCK', '', 'LOCK');
  // același comportament ca butoanele radioului: le apăsăm pe ele
  const relay = (b, label) => { b.addEventListener('click', () => orig(label)?.click()); HELP.attach(b, orig(label)?._help); };
  relay(pwr, 'PWR'); relay(scan, 'SCAN'); relay(lock, 'LOCK');
  for(const [b, label] of [[prev, 'Înapoi'], [next, 'Înainte']]){           // ținut apăsat = derulare
    let rep = null, delay = null;
    const stop = () => { clearTimeout(delay); clearInterval(rep); };
    b.addEventListener('pointerdown', e => { e.preventDefault(); orig(label)?.click(); delay = setTimeout(() => rep = setInterval(() => orig(label)?.click(), 90), 400); });
    ['pointerup', 'pointerleave', 'pointercancel'].forEach(ev => b.addEventListener(ev, stop));
    b.addEventListener('click', e => { if(e.detail === 0) orig(label)?.click(); });
  }
  lt.addEventListener('click', e => { const d = +(e.target.closest('[data-d]')?.dataset.d || 0); if(d) setLight(light + d); });
  HELP.attach(lt, H.LIGHT);
  zone.addEventListener('click', () => B.nextZone()); HELP.attach(zone, H.ZONE);
  lang.addEventListener('click', () => B.nextLang()); HELP.attach(lang, H.LANG);
  // BAND: atingere = AIR ⇄ SW, ținut = receptorul
  let lp = null, long = false;
  band.addEventListener('pointerdown', () => { long = false; clearTimeout(lp); lp = setTimeout(() => { long = true; B.openPicker(); }, 650); });
  ['pointerup', 'pointerleave', 'pointercancel'].forEach(e => band.addEventListener(e, () => clearTimeout(lp)));
  band.addEventListener('contextmenu', e => e.preventDefault());
  band.addEventListener('click', () => { if(!long) B.toggleBand(); });
  HELP.attach(band, H.BAND, { touch:false });
  Object.assign(btns, { pwr, lt, scan, zone, lang, lock });
}
const btns = {};
function setLight(v){
  light = Math.max(1, Math.min(5, v)); store.set('swLight', light);
  R.flash('LIGHT ' + light + '/5');
}

/* ---------------- lista posturilor (atingere pe CH) ---------------- */
function openList(){
  if(!list){
    list = document.createElement('div'); list.className = 'rxbox';
    list.innerHTML = `<div class="bar"><span>POSTURI · <i></i></span><button data-a="close">ÎNCHIDE</button></div><ul></ul>`;
    document.body.appendChild(list);
    list.addEventListener('click', e => {
      if(e.target.closest('[data-a="close"]')){ list.classList.remove('show'); return; }
      const li = e.target.closest('li[data-i]');
      if(li){ const c = R.CH[+li.dataset.i]; list.classList.remove('show'); if(c) B.tuneTo(c); }
    });
  }
  list.querySelector('.bar i').textContent = `${B.zoneName()} · ${B.langName()}`;
  const S = R.S;
  list.querySelector('ul').innerHTML = R.CH.map((c, i) => `<li data-i="${i}" class="${S.feed === c ? 'pin' : ''}">${S.feed === c ? '● ' : ''}${esc(c.city)} · ${esc(c.world || c.station)}${B.heard(c) ? ' ✓' : ''}
    <small>${(c.f / 1000).toFixed(3)} MHz · ${c.band} m · ${esc(langTxt(c.lang))} → ${esc(tgtTxt(c.target))}</small></li>`).join('') || '<li>Nimic acum.</li>';
  list.classList.add('show');
}
function bandTap(e){
  const el = e.target.closest('.mini > div'); if(!el) return;
  const m = el.dataset.m, cur = R.S.feed;
  const here = R.CH.filter(c => c.band === m);
  if(!here.length){ R.flash('NIMIC PE ' + m + ' M'); return; }
  const i = here.indexOf(cur);
  B.tuneTo(i >= 0 ? here[(i + 1) % here.length] : here[0]);        // a doua atingere pe aceeași bandă = următorul post
}

/* ---------------- desenarea ---------------- */
function update(){
  if(!on || !R) return;
  const S = R.S, L = S.L || {}, c = S.feed || R.CH[S.ch], pw = S.power;
  lcd.classList.toggle('off', !pw);
  lcd.style.setProperty('--b', LIGHT[light - 1]);
  root.parentNode.querySelector('.swled')?.classList.toggle('on', pw);
  const live = pw && S.streamState === 'LIVE', rx = live && L.open && L.sig > 0;
  const ind = [['SW', 1, 1], [(c && c.mode) || 'AM', pw], ['SCAN', S.scan], ['LOCK', S.lock], ['LIVE', live], ['RX', rx, 1]];
  const now = new Date();
  $('.inds').innerHTML = ind.map(([k, v, box]) => `<span class="${box ? 'box' : ''}${v && pw ? '' : ' g'}">${k}</span>`).join('')
    + `<span class="r">${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}</span>`;
  const f = S.freq || (c && c.f) || 0;
  const fk = f + '|' + pw;
  if($('.dg').dataset.k !== fk){ $('.dg').innerHTML = freqDigits(f); $('.dg').dataset.k = fk; }
  const bd = EIBI.bandOf(f);
  $('.fq .u b').textContent = bd ? bd.m + 'M' : '';
  $('.ch .n').textContent = R.CH.length ? String(S.ch + 1).padStart(2, '0') + '/' + String(R.CH.length).padStart(2, '0') : '--';
  $('.city').textContent = c ? c.city : '';
  $('.st').textContent = c ? (c.world || c.station || '') : '';
  const kv = k => root.querySelector(`[data-k="${k}"]`);
  kv('lang').textContent = c ? `${langTxt(c.lang)} → ${tgtTxt(c.target)}` : '';
  kv('prog').textContent = c ? progTxt(c) : '';
  const nx = c && EIBI.nextOn(B.sched.filter(e => !/DIGITAL/i.test(e.station)), c.f, now);
  kv('next').textContent = nx ? `${hm(nx.at.replace(':', ''))} ${nx.e.station.toUpperCase()} · ${langTxt(nx.e.lang)}` : '—';
  kv('reg').textContent = `${B.zoneName()} · ${B.langName()} ${B.langEmpty ? 0 : B.stations.filter(B.isLit).length}`;
  const ri = json(() => N.rxInfo(), {}), nt = json(() => N.net(), {});
  kv('rx').textContent = ri.name ? `${ri.name}${ri.role ? ' · ' + ri.role : ''}` : (pw ? 'SE CONECTEAZĂ…' : '—');
  kv('net').textContent = nt.metered == null ? '—' : `${nt.metered ? 'DATE MOBILE' : 'WI-FI'} · BUFFER ${String((nt.bufferMs || 0) / 1000).replace('.', ',')} S`;
  // S-metrul: nivelul real al receptorului
  const dbm = live ? LROP_APP.sdr.dbm : null;
  const lit = dbm == null ? 0 : Math.round(SDR.meter(dbm, 8.5, 15.2, 16) * 16);
  root.querySelectorAll('.bars i').forEach((b, i) => b.classList.toggle('on', pw && i < lit));
  $('.dbm').textContent = dbm == null ? (pw ? (S.streamState || '').toUpperCase() : '') : `${sUnits(dbm)}  ${Math.round(dbm)} DBM`;
  const snr = c && B.measured ? B.measured.get(c.f) : null;
  $('.snr').textContent = snr != null ? `SNR ${Math.round(snr)} DB` : (c && c.zone && c.zone !== 'EU' && B.zone === 'WORLD' ? 'ZONA ' + c.zone : 'SNR —');
  // benzile: banda curentă aprinsă, puncte = posturile din listă pe bandă (câte se aud)
  const dots = m => { const n = R.CH.filter(x => x.band === m).length; return n ? '·'.repeat(Math.min(3, n)) : ''; };
  $('.mini').innerHTML = BANDS().map(b => `<div data-m="${b.m}" class="${bd && b.m === bd.m ? 'cur' : ''}"><i>${dots(b.m)}</i>${b.m}</div>`).join('');
  // mesajele radioului (R.flash) rămân 2,5 s pe rândul de jos
  if(S.flash && S.flash !== lastFlash){ msg = S.flash; clearTimeout(msgT); msgT = setTimeout(() => { msg = null; update(); }, 2500); }
  lastFlash = S.flash;
  const held = S.held ? 'PAUZĂ · PWR = PLAY' : '';
  const why = B.langEmpty ? `NIMIC ÎN ${B.langName()} ACUM SPRE ${B.zoneName()}` : '';
  $('.msg').textContent = msg || held || why || (pw && S.streamState && !['LIVE', 'OFF'].includes(S.streamState) ? S.streamState + '…' : '');
  // butoanele
  btns.pwr.classList.toggle('on', pw); btns.pwr.classList.toggle('idle', !pw || S.held);
  btns.scan.classList.toggle('on', !!S.scan); btns.lock.classList.toggle('on', S.lock);
  btns.zone.querySelector('small').textContent = B.zoneName();
  btns.lang.querySelector('small').textContent = B.langName();
  btns.lt.querySelector('em').innerHTML = [...Array(5)].map((_, i) => `<i class="${i < light ? 'on' : ''}"></i>`).join('');
}

return {
  init(r, api){ R = r; B = api; build(); },
  show(v){ on = v; document.body.classList.toggle('swmode', v); if(v) update(); else if(list) list.classList.remove('show'); },
  update,
  back(){ if(list && list.classList.contains('show')){ list.classList.remove('show'); return true; } return false; },
};
})();
