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
let lastVol = -1, lastNoise = -1;

const freqTxt = f => f >= 30000 ? (f/1000).toFixed(3) + ' MHz' : f + ' kHz';
const urlOf = c => c.url || (c.mount ? CFG.streamBase + c.mount : null);
const album = c => (c.url ? (c.source || 'Stream') : 'LiveATC') + ' · ' + CFG.brand;

function setPlaylist(chs){
  list = chs.filter(urlOf);
  N.setPlaylist(JSON.stringify(list.map(c => ({ name:c.name, freq:freqTxt(c.f), url:urlOf(c), album:album(c) }))));
}

window.LROP_APP = {
  version: N.version(),
  connect(c){
    const i = list.indexOf(c);
    if(i < 0){ R && R.dlog('APP: canal fără sursă ' + c.name); return; }
    N.select(i);
  },
  disconnect(){ if(R && !R.S.power) N.powerOff(); else N.stop(); },
  hold(){ N.pause(); },
  levels(v, n){
    if(Math.abs(v - lastVol) > .004 || (v === 0) !== (lastVol === 0)){ lastVol = v; N.setVolume(v); }
    if(Math.abs(n - lastNoise) > .002 || (n === 0) !== (lastNoise === 0)){ lastNoise = n; N.setNoise(n); }
  },
  init(api){
    R = api;
    setPlaylist(R.FEEDS);
    try{ JSON.parse(N.drainLog()).forEach(l => R.dlog(l)); }catch(e){}
    R.dlog('APP ' + this.version);
    // aplicația redeschisă cât radioul cânta în fundal: pagina preia starea serviciului
    try{
      const st = JSON.parse(N.status()), c = list[st.index];
      if(c && st.state !== 'OFF'){
        const S = R.S;
        S.power = true; S.held = !!st.held; S.feed = c; S.freq = c.f; S.streamState = st.state;
        const i = R.CH.indexOf(c); if(i >= 0) S.ch = i;
        R.save(); R.update(); R.syncBtns();
      }
    }catch(e){}
  },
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
