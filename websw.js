/* ================= UNDE SCURTE PE SITE (nu și în aplicația Android) =================
   Ca în aplicație: BAND comută AIR ⇄ SW, cu aceeași listă (sw-list.js). Diferă receptoarele: un site nu are voie
   să ceară sunet de la UberSDR (setarea lor pentru pagini din afară e oprită), așa că aici sunetul vine de la
   receptoare PhantomSDR+ / NovaSDR care acoperă 0–30 MHz și răspund pe https. Sunt doar în Europa, deci pe site
   merg zonele EU și ME; restul listei e doar în aplicație.
   Protocolul (documentat în depozitele lor): WebSocket /audio → un mesaj JSON cu setările, apoi pachete cu sunet:
     - PhantomSDR+: CBOR { codec:'flac'|'opus', data, pwr, … }
     - NovaSDR:     „NSDA” + antet fix, cu cadre Opus sau ADPCM
   Acordul: { cmd:'demodulation' } + { cmd:'window', l, m, r } (în pași de FFT), pe aceeași conexiune.
   Un ascultător = o conexiune; se închide la 8 s după ce oprești radioul sau treci pe AIR. */
(() => {
if(window.LropNative) return;
const RX = {
  messina: { name:'IW9GDC', loc:'Messina, Sicilia',   lat:38.10, lon:15.55, ws:'wss://novasdr.iw9gdc.it/audio' },
  polonia: { name:'SP9IPZ', loc:'Jaworzno, Polonia',  lat:50.20, lon:19.27, ws:'wss://hf.sp9ipz.pl/audio' },
  atena:   { name:'SV1BTL', loc:'Atena, Grecia',      lat:38.01, lon:23.80, ws:'wss://phantomsdr.no-ip.org/audio' },
};
const ZONES = { EU:['messina', 'polonia', 'atena'], ME:['atena', 'messina'] };
const BW = 4500, SETTLE_MS = 300, LINGER_MS = 8000, OPEN_MS = 9000, BUSY_MS = 5 * 60000, RETRY_MS = 15000;

const store = {
  get(k, d){ try{ const v = localStorage.getItem('lropm.' + k); return v == null ? d : JSON.parse(v); }catch(e){ return d; } },
  set(k, v){ try{ localStorage.setItem('lropm.' + k, JSON.stringify(v)); }catch(e){} },
};
const pins = store.get('swpin', {});
const busy = {};                                    // receptor → până când îl ocolim (plin, căzut)
const receivers = zone => {
  const l = ZONES[zone] || [], p = pins[zone], all = RX[p] ? [p, ...l.filter(k => k !== p)] : l;
  return all.map(k => Object.assign({ key:k }, RX[k]));
};

/* ---------------- decodoarele (lib/, MIT, github.com/eshaz/wasm-audio-decoders) ---------------- */
const scripts = {};
const load = (src, g) => window[g] ? Promise.resolve() : scripts[src] || (scripts[src] = new Promise((ok, no) => {
  const s = document.createElement('script'); s.src = src; s.onload = ok; s.onerror = () => { delete scripts[src]; no(new Error(src)); };
  document.head.appendChild(s);
}));
const DEC = {
  opus: () => load('lib/opus-decoder.min.js', 'opus-decoder').then(() => new window['opus-decoder'].OpusDecoder({ channels:1 })),
  flac: () => load('lib/flac-decoder.min.js', 'flac-decoder').then(() => new window['flac-decoder'].FLACDecoder()),
};

/* ---------------- pachetele ---------------- */
const text = new TextDecoder();
function cbor(b){                                   // cât folosește PhantomSDR+: hărți, texte, numere, octeți
  const dv = new DataView(b.buffer, b.byteOffset, b.byteLength); let p = 0;
  const num = a => { if(a < 24) return a;
    if(a === 24) return b[p++];
    if(a === 25){ p += 2; return dv.getUint16(p - 2); }
    if(a === 26){ p += 4; return dv.getUint32(p - 4); }
    if(a === 27){ p += 8; return Number(dv.getBigUint64(p - 8)); }
    throw new Error('cbor'); };
  const item = () => {
    const h = b[p++], a = h & 31; let n;
    switch(h >> 5){
      case 0: return num(a);
      case 1: return -1 - num(a);
      case 2: n = num(a); p += n; return b.subarray(p - n, p);
      case 3: n = num(a); p += n; return text.decode(b.subarray(p - n, p));
      case 4: return Array.from({ length:num(a) }, item);
      case 5: { const o = {}; for(n = num(a); n > 0; n--){ const k = item(); o[k] = item(); } return o; }
      case 6: num(a); return item();
    }
    if(a === 20 || a === 21) return a === 21;
    if(a === 25){ p += 2; const v = dv.getUint16(p - 2), e = v >> 10 & 31, f = v & 1023;
      return (v >> 15 ? -1 : 1) * (e === 0 ? f * 2 ** -24 : e === 31 ? (f ? NaN : Infinity) : (1 + f / 1024) * 2 ** (e - 15)); }
    if(a === 26){ p += 4; return dv.getFloat32(p - 4); }
    if(a === 27){ p += 8; return dv.getFloat64(p - 8); }
    return null;
  };
  return item();
}
function nsda(b){                                   // antetul NovaSDR (docs/PROTOCOL.md)
  const dv = new DataView(b.buffer, b.byteOffset, b.byteLength), frames = [];
  for(let p = 38, n = dv.getUint16(36, true); n > 0 && p + 2 <= b.length; n--){
    const len = dv.getUint16(p, true); frames.push(b.subarray(p + 2, p + 2 + len)); p += 2 + len; }
  return { codec:b[5] === 2 ? 'opus' : b[5] === 1 ? 'adpcm' : '?', pwr:dv.getFloat32(32, true), frames };
}
function packet(b){
  if(b[0] === 0x4E && b[1] === 0x53 && b[2] === 0x44 && b[3] === 0x41) return nsda(b);
  const c = cbor(b); return { codec:c.codec || 'flac', pwr:c.pwr, frames:[c.data] };
}

/* ---------------- redarea: ca receptorul KiwiSDR din sdr.js, cu alt protocol ---------------- */
class Player extends SDR.KiwiPlayer {
  constructor(){ super(); this.dec = null; this.decFor = ''; this.set = null; }
  start(c, onState){
    clearTimeout(this.lingerT);
    if(this.ws && this.ws.readyState === 1 && this.set && this.zone === c.zone && !this.moved){   // aceeași zonă: doar acord
      const tok = ++this.token;
      this.ch = c; this.onState = onState;
      if(this._tune()){ this._wait(tok); this._set('CONNECT', tok); return; }
    }
    this._drop(); this.moved = false;
    const tok = ++this.token;
    this.ch = c; this.onState = onState; this.zone = c.zone; this.drops = 0;
    if(!this.ctx){ this._set('NO AUDIO', tok); return; }
    this._again(tok);
  }
  // oprit sau alt post: conexiunea mai stă puțin, ca ◀ ▶ să fie doar un acord
  stop(){
    this.token++; clearTimeout(this.timer); clearTimeout(this.retryT); clearTimeout(this.lingerT);
    this.dbm = null; this.state = 'OFF'; this.setVolume(0);
    if(this.ws && this.ws.readyState === 1 && this.set) this.lingerT = setTimeout(() => this._drop(), LINGER_MS);
    else this._drop();
  }
  _drop(){
    clearTimeout(this.timer); clearTimeout(this.lingerT);
    const w = this.ws; this.ws = null; this.set = null; this.rx = null; this.dbm = null;
    if(w){ w.onopen = w.onmessage = w.onclose = w.onerror = null; try{ w.close(); }catch(e){} }
  }
  _again(tok){
    const all = receivers(this.zone), now = Date.now(), ok = all.filter(r => !(busy[r.key] > now));
    this.queue = ok.length ? ok : all;
    this._next(tok);
  }
  _next(tok){
    if(tok !== this.token) return;
    const r = this.queue.shift();
    if(r){ this._open(r, tok); return; }
    this._set('NO RX', tok);                                            // toate au picat (de obicei n-avem noi rețea)
    for(const k in busy) delete busy[k];
    this.retryT = setTimeout(() => { if(tok === this.token) this._again(tok); }, RETRY_MS);
  }
  _fail(tok, why){
    if(tok !== this.token) return;
    const r = this.rx; this._drop(); this.lastErr = why;
    log(`SW: ${r ? r.name : '?'} ${why} → următorul`);
    if(r) busy[r.key] = Date.now() + BUSY_MS;
    this._next(tok);
  }
  _wait(tok){                                                            // până la primul sunet al postului nou
    this.got = false; this.nextT = 0; this.deaf = Date.now() + SETTLE_MS;
    clearTimeout(this.timer); this.timer = setTimeout(() => { if(!this.got) this._fail(tok, 'TIMEOUT'); }, OPEN_MS);
  }
  _open(r, tok){
    this.rx = r; this.set = null; this._set('CONNECT', tok); this._wait(tok);
    log(`SW → ${r.name} (${r.loc})`);
    let w; try{ w = new WebSocket(r.ws); }catch(e){ this._fail(tok, 'BLOCKED'); return; }
    this.ws = w; w.binaryType = 'arraybuffer';
    w.onmessage = e => { if(w === this.ws) typeof e.data === 'string' ? this._text(e.data) : this._audio(new Uint8Array(e.data)); };
    w.onclose = e => {
      if(w !== this.ws) return;
      if(!this.got || this.state === 'OFF' || ++this.drops > 1 || e.code === 4003){   // plin, refuzat sau cade des → altul
        this.state === 'OFF' ? this._drop() : this._fail(this.token, e.code === 4003 ? 'BUSY' : 'NO LINK'); return; }
      this._drop(); this._set('CONNECT', this.token);                    // o cădere: același receptor, încă o dată
      const t = this.token; this.retryT = setTimeout(() => { if(t === this.token) this._open(r, t); }, 2000);
    };
  }
  _text(t){
    let s; try{ s = JSON.parse(t); }catch(e){ return; }
    if(!s || !s.fft_result_size || !s.total_bandwidth) return;           // alte mesaje (ex. limita de timp a stației)
    this.set = s; this.deaf = Date.now() + SETTLE_MS;
    if(!this._tune()) this._fail(this.token, 'NO RX');
  }
  _tune(){
    const s = this.set, f = this.ch.f * 1000, bin = hz => (hz - s.basefreq) / s.total_bandwidth * s.fft_result_size;
    if(f - BW < s.basefreq || f + BW > s.basefreq + s.total_bandwidth) return false;
    this._send(JSON.stringify({ cmd:'demodulation', demodulation:'AM' }));
    this._send(JSON.stringify({ cmd:'window', l:Math.floor(bin(f - BW)), m:bin(f), r:Math.ceil(bin(f + BW)) }));
    return true;
  }
  _audio(b){
    if(this.state === 'OFF' || !this.set || Date.now() < this.deaf) return;
    let k; try{ k = packet(b); }catch(e){ return; }
    const tok = this.token;
    this._decode(k).then(d => {
      if(!d || !d.pcm.length || tok !== this.token) return;
      if(k.pwr > 0){ const dbm = 10 * Math.log10(k.pwr / 4) + (+this.set?.smeter_offset || 0);        // S-metrul receptorului
        this.dbm = this.got && this.dbm != null ? this.dbm + (dbm - this.dbm) * .3 : dbm; }
      if(!this.got){ this.got = true; clearTimeout(this.timer); this._set('LIVE', tok); }
      this.rate = d.rate; this._play(d.pcm);
    });
  }
  // pe rând, ca pachetele să iasă în ordine și cât se încarcă decodorul
  _decode(k){
    if(k.codec === 'adpcm') return Promise.resolve(adpcm(k.frames, this.set.audio_max_sps || 12000));
    if(!DEC[k.codec]) return Promise.resolve(null);
    if(this.decFor !== k.codec){ this.decFor = k.codec; this.dec = DEC[k.codec]().then(d => d.ready.then(() => d));
      this.dec.catch(e => { this.decFor = ''; log('SW: decodorul ' + e.message); }); }
    const run = (this.chain || Promise.resolve()).then(() => this.dec).then(d => d.decodeFrames(k.frames))
      .then(o => o.samplesDecoded ? { pcm:o.channelData[0], rate:o.sampleRate } : null).catch(() => null);
    return this.chain = run;
  }
}
const STEP = [7,8,9,10,11,12,13,14,16,17,19,21,23,25,28,31,34,37,41,45,50,55,60,66,73,80,88,97,107,118,130,143,157,173,190,209,230,253,
  279,307,337,371,408,449,494,544,598,658,724,796,876,963,1060,1166,1282,1411,1552,1707,1878,2066,2272,2499,2749,3024,3327,3660,4026,
  4428,4871,5358,5894,6484,7132,7845,8630,9493,10442,11487,12635,13899,15289,16818,18500,20350,22385,24623,27086,29794,32767];
const IDX = [-1,-1,-1,-1,2,4,6,8];
function adpcm(frames, rate){
  const out = [];
  for(const b of frames){
    const dv = new DataView(b.buffer, b.byteOffset, b.byteLength);
    for(let p = 0; p + 6 <= b.length;){
      let v = dv.getInt16(p, true), i = Math.min(88, b[p + 2]); const n = dv.getUint16(p + 4, true); p += 6;
      for(let k = 0; k < n && p + (k >> 1) < b.length; k++){
        const c = k & 1 ? b[p + (k >> 1)] >> 4 : b[p + (k >> 1)] & 15, s = STEP[i];
        const d = (s >> 3) + (c & 1 ? s >> 2 : 0) + (c & 2 ? s >> 1 : 0) + (c & 4 ? s : 0);
        v = Math.max(-32768, Math.min(32767, c & 8 ? v - d : v + d)); i = Math.max(0, Math.min(88, i + IDX[c & 7])); out.push(v / 32768);
      }
      p += n + 1 >> 1;
    }
  }
  return { pcm:Float32Array.from(out), rate };
}

/* ---------------- ce îi trebuie benzii și afișajului (în aplicație: partea nativă) ---------------- */
let log = () => {}, player = null;
const HOME = [44.43, 26.10];
const km = r => { const d = Math.PI / 180, h = Math.sin((r.lat - HOME[0]) * d / 2) ** 2 + Math.cos(HOME[0] * d) * Math.cos(r.lat * d) * Math.sin((r.lon - HOME[1]) * d / 2) ** 2;
  return Math.round(12742 * Math.asin(Math.sqrt(h))); };
window.LROP_WEB = {
  Player, RX, ZONES,
  attach(p, dlog){ player = p; log = dlog; },
  zones: Object.keys(ZONES),
  eibi: () => '', refreshEibi(){}, loadReceivers(){ setTimeout(() => window.LROP_BAND && LROP_BAND.onNative({ type:'receivers' }), 0); },
  receivers: zone => JSON.stringify(receivers(zone).map(r => ({ id:r.key, name:r.name, loc:r.loc, free:-1, max:-1, snr:0, km:km(r),
    pinned:pins[zone] === r.key, main:true }))),
  pinReceiver(id, zone){ if(id) pins[zone] = id; else delete pins[zone]; store.set('swpin', pins); for(const k in busy) delete busy[k]; if(player) player.moved = true; },
  rxInfo(){ const r = player && player.rx, z = player && player.zone;
    return JSON.stringify(r ? { name:r.name, loc:r.loc, role:pins[z] === r.key ? 'FIXAT' : r.key === ZONES[z][0] ? '' : 'REZERVĂ' } : { name:'', loc:'', role:'' }); },
  net(){ const c = navigator.connection; return JSON.stringify({ metered:!!c && c.type === 'cellular', bufferMs:350 }); },
  _packet: packet, _adpcm: adpcm,                                         // pentru teste
};
addEventListener('online', () => { if(player && player.state === 'NO RX'){ clearTimeout(player.retryT); player._again(player.token); } });
})();
