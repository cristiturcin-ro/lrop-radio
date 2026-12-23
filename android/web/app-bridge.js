/* ================= APLICAȚIA ANDROID: legătura pagină ↔ partea nativă =================
   Se încarcă doar în aplicație (când există window.LropNative – vezi Bridge.kt).
   mobile.html cheamă LROP_APP.connect / disconnect / hold / levels în loc de <audio>,
   iar sunetul îl redă serviciul nativ (Media3): merge cu ecranul blocat, are notificare
   cu ◀ ▶ și pauză, butoane Bluetooth, Wi-Fi lock și reconectare.
   Nativul răspunde prin window.LROP_onNative({type:'state'|'tune'|'held'|'log', ...}). */
(() => {
const N = window.LropNative;
const CFG = window.RADIO_CONFIG;
let R = null;              // interiorul radioului, dat de mobile.html la init
let list = [];             // posturile trimise nativului (◀ ▶ din notificare merg prin ele)
let lastVol = -1, lastNoise = -1, lastSq = null;

const freqTxt = f => f >= 30000 ? (f/1000).toFixed(3) + ' MHz' : f + ' kHz';
// sursa fiecărui canal: stream direct, LiveATC sau receptor SDR ales de partea nativă
// (uber:// = unde scurte, UberSDR · kiwi:// = aviație HF, KiwiSDR)
const urlOf = c => c.rx ? `${c.group === 'SW' ? 'uber' : 'kiwi'}://sdr?f=${c.f}&m=${(c.mode || 'AM').toLowerCase()}` + (c.zone ? '&z=' + c.zone : '')
                 : c.url || (c.mount ? CFG.streamBase + c.mount : null);
const album = c => (c.rx ? c.source || 'SDR' : c.url ? (c.source || 'Stream') : 'LiveATC') + ' · ' + CFG.brand;

function setPlaylist(chs){                 // (și BAND o cheamă: AIR ⇄ SW, posturile SW care se aud)
  list = chs.filter(urlOf);
  N.setPlaylist(JSON.stringify(list.map(c => ({ name:c.name, freq:freqTxt(c.f), url:urlOf(c), album:album(c) }))));
}

window.LROP_APP = {
  version: N.version(),
  // nivelul și numele receptorului SDR curent (pentru S-metru și afișaj)
  sdr: {
    get dbm(){ const d = N.dbm(); return d < -900 ? null : d; },
    // semnal peste zgomot (dB), măsurat de receptor chiar acum (doar pe SW)
    get snr(){ const d = N.snr(); return d < -900 ? null : d; },
    get rx(){ const n = N.rxName(); return n ? { name:n } : null; },
  },
  connect(c){
    const i = list.indexOf(c);
    if(i < 0){ R && R.dlog('APP: canal fără sursă ' + c.name); return; }
    N.select(i);
  },
  disconnect(){ if(R && !R.S.power) N.powerOff(); else N.stop(); },
  hold(){ N.pause(); },
  // volumul (VOL² × cât de bine e acordat) + pragul squelch-ului; pe SDR squelch-ul îl face nativul,
  // după nivelul real, ca să meargă și cu ecranul blocat
  levels(L){
    if(!R) return;                       // prima desenare a paginii, înainte de init
    const S = R.S, web = R.isSdr(S.feed);
    const v = web ? (S.power && !S.held && L.sig > 0 ? S.vol * S.vol * L.sig : 0) : Math.min(1, L.streamVol);
    const sq = (!web || S.mon || S.sql < .03) ? -1 : S.sql;
    // SW: cât se face acordul se aude fâșâitul dintre posturi, ca atunci când treci cu acul peste scală
    const tuning = S.feed && S.feed.group === 'SW' && S.power && !S.held && ['CONNECT', 'BUFFER'].includes(S.streamState);
    const n = tuning ? S.vol * S.vol * .16 : L.noiseVol;
    if(Math.abs(v - lastVol) > .004 || (v === 0) !== (lastVol === 0) || sq !== lastSq){ lastVol = v; lastSq = sq; N.setLevels(v, sq); }
    if(Math.abs(n - lastNoise) > .002 || (n === 0) !== (lastNoise === 0)){ lastNoise = n; N.setNoise(n); }
  },
  setPlaylist,
  // SCAN pe canale: îl face serviciul (6 s pe AIR, 8 s pe SW), ca să meargă și cu ecranul blocat
  scan(on){ N.scan(!!on, window.LROP_BAND && LROP_BAND.band === 'SW' ? 8000 : 6000); },
  onUpdate(){ if(window.LROP_BAND) LROP_BAND.onUpdate(); },
  init(api){
    R = api;
    try{ JSON.parse(N.drainLog()).forEach(l => R.dlog(l)); }catch(e){}
    R.dlog('APP ' + this.version);
    setPlaylist(R.FEEDS);
    const band = window.LROP_BAND ? LROP_BAND.init(R) : Promise.resolve();
    band.catch(e => R.dlog('BAND: ' + e)).then(() => this.sync());
  },
  // aplicația redeschisă cât radioul cânta în fundal: pagina preia starea serviciului (după adresa postului)
  sync(){
    try{
      const st = JSON.parse(N.status()), c = list.find(x => urlOf(x) === st.url);
      if(c && st.state !== 'OFF'){
        const S = R.S;
        S.power = true; S.held = !!st.held; S.feed = c; S.freq = c.f; S.streamState = st.state;
        const i = R.CH.indexOf(c); if(i >= 0) S.ch = i;
        R.save(); R.update(); R.syncBtns();
      }
    }catch(e){}
  },
};

// butonul Înapoi al telefonului: închide ce e deschis (jurnal, lista de receptoare); 1 = s-a închis ceva
window.LROP_back = () => {
  const l = document.getElementById('logbox');
  if(l && l.classList.contains('show')){ l.classList.remove('show'); return 1; }
  return window.LROP_BAND && LROP_BAND.back() ? 1 : 0;
};

window.LROP_onNative = ev => {
  if(!R) return;
  const S = R.S;
  switch(ev.type){
    case 'log': R.dlog(ev.line); return;
    case 'state':
      if(ev.state === 'OFF' && S.power && S.feed) return;       // oprire scurtă între două canale
      if(!S.feed) return;
      S.streamState = ev.state; R.update(); return;
    case 'held':
      S.held = !!ev.on;
      if(S.held){ R.stopScan(); if(S.feed) S.streamState = 'PAUSED'; }
      R.update(); R.syncBtns(); return;
    case 'scan':                                               // serviciul a oprit scanarea (pauză, ◀ ▶ din notificare)
      if(!ev.on && S.scan){ S.scan = null; R.update(); R.syncBtns(); } return;
    case 'receivers': case 'eibi':
      if(window.LROP_BAND) LROP_BAND.onNative(ev); return;
    case 'tune': {                                              // ◀ ▶ din notificare / Bluetooth
      const c = list[ev.index];
      if(!c || S.feed === c) return;
      S.feed = c; S.freq = c.f;
      const i = R.CH.indexOf(c); if(i >= 0) S.ch = i;
      R.save(); R.update(); return;
    }
  }
};
})();
