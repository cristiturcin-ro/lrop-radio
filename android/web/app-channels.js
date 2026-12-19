/* ================= CANALE DOAR ÎN APLICAȚIE =================
   Aviație pe unde scurte (HF, USB), ascultată prin receptoare KiwiSDR publice din Europa –
   aplicația alege singură receptorul (sau pe cel fixat de tine: apăsare lungă pe BAND).
   Se adaugă în RADIO_CONFIG înainte să pornească radioul; pe site nu există. */
(() => {
const CFG = window.RADIO_CONFIG;
const HF = [
  { f:3413,  name:'SHANNON VOLMET', btn:'VOLMET 3413',  tz:'Europe/Dublin',
    info:'Shannon VOLMET (Irlanda) – meteo pentru aeroporturile din Europa, citit non-stop. 3413 kHz, cel mai bun noaptea.' },
  { f:5505,  name:'SHANNON VOLMET', btn:'VOLMET 5505',  tz:'Europe/Dublin',
    info:'Shannon VOLMET (Irlanda) – meteo pentru aeroporturile din Europa, citit non-stop. 5505 kHz, merge zi și noapte.' },
  { f:8957,  name:'SHANNON VOLMET', btn:'VOLMET 8957',  tz:'Europe/Dublin',
    info:'Shannon VOLMET (Irlanda) – 8957 kHz, cel mai bun ziua.' },
  { f:13264, name:'SHANNON VOLMET', btn:'VOLMET 13264', tz:'Europe/Dublin',
    info:'Shannon VOLMET (Irlanda) – 13264 kHz, la amiază.' },
  { f:5450,  name:'RAF VOLMET',     btn:'RAF VOLMET',   tz:'Europe/London',
    info:'RAF VOLMET (Marea Britanie) – meteo pentru bazele aeriene militare britanice. 5450 kHz.' },
  { f:5616,  name:'SHANWICK OCEAN', btn:'NAT 5616',     tz:'Europe/Dublin',
    info:'Shanwick Radio (Ballygirreen, Irlanda) – traficul de peste Atlanticul de Nord: rapoarte de poziție ale avioanelor transatlantice. NAT-B, 5616 kHz (noaptea).' },
  { f:8864,  name:'SHANWICK OCEAN', btn:'NAT 8864',     tz:'Europe/Dublin',
    info:'Shanwick Radio – trafic oceanic NAT-B, 8864 kHz (ziua).' },
  { f:8879,  name:'SHANWICK OCEAN', btn:'NAT 8879',     tz:'Europe/Dublin',
    info:'Shanwick Radio – trafic oceanic NAT-C, 8879 kHz (ziua).' },
  { f:11336, name:'SHANWICK OCEAN', btn:'NAT 11336',    tz:'Europe/Dublin',
    info:'Shanwick Radio – trafic oceanic NAT-C, 11336 kHz (la amiază).' },
].map(c => Object.assign({ group:'HF', mode:'USB', nominal:false, rx:['auto'], source:'KiwiSDR' }, c));

// după ultimul canal de aviație (◀ ▶ trec prin ele imediat după Hong Kong)
const lastAv = CFG.channels.map(c => c.group).lastIndexOf('AV');
CFG.channels.splice(lastAv + 1, 0, ...HF);
CFG.groups.splice(1, 0, { id:'HF', name:'HF·SDR', info:'Aviație pe unde scurte: VOLMET (meteo) și traficul oceanic Shanwick, prin receptoare KiwiSDR din Europa.' });
CFG.bands.unshift({ name:'HF', lo:2000, hi:30000, mode:'USB', step:1 });
CFG.receivers = Object.assign(CFG.receivers || {}, { auto: { type:'kiwi', name:'AUTO', url:'kiwi://sdr' } });
})();
