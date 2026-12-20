/* ================= PROGRAMUL EiBi (doar în aplicație) =================
   EiBi (eibispace.de) = lista cu toate emisiunile pe unde scurte, pe sezoane (A = vară, B = iarnă).
   Formatul CSV: kHz;Time(UTC);Days;ITU;Station;Lng;Target;Remarks;P;Start;Stop
   EIBI.parse(text) → emisiunile din benzile scalei; EIBI.activeNow(list) → ce e în eter acum spre zona
   noastră (Europa, Orientul Mijlociu, Africa de Nord, Caucaz), câte una pe frecvență, cu orașul postului
   (sediul radioului, nu emițătorul). */
window.EIBI = (() => {
// benzile de radiodifuziune de pe scală (kHz)
const BANDS = [
  { m:'49', lo:5900,  hi:6200 },
  { m:'41', lo:7200,  hi:7450 },
  { m:'31', lo:9400,  hi:9900 },
  { m:'25', lo:11600, hi:12100 },
  { m:'22', lo:13570, hi:13870 },
  { m:'19', lo:15100, hi:15800 },
  { m:'16', lo:17480, hi:17900 },
];
const bandOf = f => BANDS.find(b => f >= b.lo && f <= b.hi) || null;

// postul → orașul de unde emite radioul (primul care se potrivește). Altfel: capitala țării (ITU).
const STATIONS = [
  [/\bBBC\b/i, 'LONDRA'], [/\bVOA\b|Voice of America/i, 'WASHINGTON'], [/R(adio)? Free Asia|\bRFA\b/i, 'WASHINGTON'],
  [/R(adio)? Liberty|R(adio)? Free Europe|\bRFE\b|R(adio)? Svoboda|R(adio)? Azadi|R(adio)? Farda|R(adio)? Mashaal/i, 'PRAGA'],
  [/R(adio)? Mart[ií]/i, 'MIAMI'], [/\bCRI\b|China R(adio)? Int|\bCNR\b|Voice of the Strait/i, 'PEKIN'],
  [/\bKBS\b/i, 'SEUL'], [/\bNHK\b|R(adio)? Japan/i, 'TOKIO'], [/R(adio)? Romania|\bRRI\b|R(adio)? Rom[aâ]nia/i, 'BUCUREȘTI'],
  [/\bRFI\b|R(adio)? France/i, 'PARIS'], [/Deutsche Welle|\bDW\b/i, 'BONN'], [/Vatican|Vaticana/i, 'VATICAN'],
  [/\bTRT\b|Voice of Turkey/i, 'ANKARA'], [/R(adio)? Taiwan|\bRTI\b/i, 'TAIPEI'], [/Voice of Korea|KCBS|Pyongyang/i, 'PHENIAN'],
  [/VO Vietnam|Voice of Vietnam/i, 'HANOI'], [/All India|\bAIR\b|Akashvani/i, 'DELHI'], [/R(adio)? Exterior|\bREE\b/i, 'MADRID'],
  [/R(adio)? Habana|R(adio)? Rebelde/i, 'HAVANA'], [/R(adio)? New Zealand/i, 'WELLINGTON'], [/\bWRMI\b/i, 'OKEECHOBEE'],
  [/\bWWCR\b/i, 'NASHVILLE'], [/\bWHRI\b/i, 'CYPRESS CREEK'], [/R(adio)? Slovakia/i, 'BRATISLAVA'], [/R(adio)? Prague|R(adio)? Praha/i, 'PRAGA'],
  [/Channel 292/i, 'ROHRBACH'], [/Voice of Greece|\bERT\b/i, 'ATENA'], [/R(adio)? Ukraine|UR Int/i, 'KIEV'],
  [/\bIRIB\b|VO ?IRI|Pars Today|R(adio)? Mashhad/i, 'TEHERAN'], [/R(adio)? Pakistan/i, 'ISLAMABAD'], [/R(adio)? Tirana/i, 'TIRANA'],
  [/Voice of Nigeria/i, 'ABUJA'], [/R(adio)? Thailand/i, 'BANGKOK'], [/R(adio)? Kuwait/i, 'KUWEIT'], [/Saudi|R(adio)? Riyadh/i, 'RIAD'],
  [/R(adio)? Cairo|Egypt/i, 'CAIRO'], [/Algérie|R(adio)? Algeria|Alger/i, 'ALGER'], [/RTM|Maroc/i, 'RABAT'],
  [/R(adio)? Australia|ABC/i, 'MELBOURNE'], [/R(adio)? Canada|\bRCI\b|CFRX|CFVP|CKZN|CKZU/i, 'TORONTO'],
  [/Shortwave R(adio)?/i, 'SCOȚIA'], [/R(adio)? Belarus|Belarus/i, 'MINSK'], [/Voice of Russia|Sputnik|R(adio)? Rossii|Radio Rossii/i, 'MOSCOVA'],
  [/Trans World|\bTWR\b/i, 'BONAIRE'], [/Adventist|\bAWR\b/i, 'SILVER SPRING'], [/R(adio)? Bulgaria/i, 'SOFIA'],
  [/R(adio)? Serbia|Int\.? R(adio)? Serbia/i, 'BELGRAD'], [/R(adio)? Japan|Shiokaze/i, 'TOKIO'],
];
const CAPITAL = {
  ROU:'BUCUREȘTI', G:'LONDRA', F:'PARIS', D:'BERLIN', CHN:'PEKIN', RUS:'MOSCOVA', USA:'WASHINGTON', IRN:'TEHERAN',
  IND:'DELHI', J:'TOKIO', KOR:'SEUL', KRE:'PHENIAN', TUR:'ANKARA', EGY:'CAIRO', ARS:'RIAD', VTN:'HANOI', TWN:'TAIPEI',
  CUB:'HAVANA', AUS:'CANBERRA', NZL:'WELLINGTON', CAN:'OTTAWA', BUL:'SOFIA', GRC:'ATENA', SRB:'BELGRAD', HNG:'BUDAPESTA',
  CZE:'PRAGA', POL:'VARȘOVIA', UKR:'KIEV', BLR:'MINSK', I:'ROMA', E:'MADRID', POR:'LISABONA', HOL:'AMSTERDAM',
  BEL:'BRUXELLES', AUT:'VIENA', SUI:'BERNA', CVA:'VATICAN', S:'STOCKHOLM', NOR:'OSLO', FIN:'HELSINKI', DNK:'COPENHAGA',
  ISL:'REYKJAVIK', IRL:'DUBLIN', ALB:'TIRANA', MDA:'CHIȘINĂU', ARM:'EREVAN', GEO:'TBILISI', AZE:'BAKU', KAZ:'ASTANA',
  UZB:'TAȘKENT', TJK:'DUȘANBE', MNG:'ULAANBAATAR', PAK:'ISLAMABAD', AFG:'KABUL', BGD:'DHAKA', CLN:'COLOMBO', THA:'BANGKOK',
  INS:'JAKARTA', MLA:'KUALA LUMPUR', PHL:'MANILA', SNG:'SINGAPORE', B:'BRASILIA', ARG:'BUENOS AIRES', MEX:'MEXICO',
  NIG:'ABUJA', ETH:'ADDIS ABEBA', KEN:'NAIROBI', MDG:'ANTANANARIVO', AFS:'PRETORIA', MRC:'RABAT', ALG:'ALGER', TUN:'TUNIS',
  LBY:'TRIPOLI', SDN:'KHARTOUM', SYR:'DAMASC', JOR:'AMMAN', ISR:'IERUSALIM', KWT:'KUWEIT', OMA:'MUSCAT', UAE:'ABU DHABI',
  QAT:'DOHA', BHR:'MANAMA', YEM:'SANAA', IRQ:'BAGDAD', SVK:'BRATISLAVA', SVN:'LJUBLJANA', HRV:'ZAGREB', BIH:'SARAJEVO',
  MKD:'SKOPJE', MNE:'PODGORICA', LTU:'VILNIUS', LVA:'RIGA', EST:'TALLINN', LUX:'LUXEMBURG', MLT:'VALLETTA', CYP:'NICOSIA',
  ATN:'BONAIRE', GUM:'GUAM', ASC:'ASCENSION', STP:'SAO TOME', MDR:'MADEIRA', NPL:'KATMANDU', MYA:'NAYPYIDAW', LAO:'VIENTIANE',
  CBG:'PHNOM PENH', PNG:'PORT MORESBY', ZMB:'LUSAKA', ZWE:'HARARE', CME:'YAOUNDE', GHA:'ACCRA', MLI:'BAMAKO', SEN:'DAKAR',
  ERI:'ASMARA', SOM:'MOGADISHU', TZA:'DODOMA', UGA:'KAMPALA', RRW:'KIGALI', SWZ:'MBABANE', BOT:'GABORONE', NMB:'WINDHOEK',
  PRU:'LIMA', CHL:'SANTIAGO', CLM:'BOGOTA', VEN:'CARACAS', EQA:'QUITO', BOL:'LA PAZ', PRG:'ASUNCION', URG:'MONTEVIDEO',
};
function cityOf(station, itu){
  for(const [re, c] of STATIONS) if(re.test(station)) return c;
  return CAPITAL[itu] || (station || '?').toUpperCase().slice(0, 12);
}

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
function onTime(t, mins){                   // „0300-0356”, minute de la miezul nopții UTC
  const m = /^(\d{2})(\d{2})-(\d{2})(\d{2})$/.exec((t || '').trim());
  if(!m) return true;
  const a = +m[1] * 60 + +m[2], b = +m[3] * 60 + +m[4];
  if(a === b) return true;                  // 0000-2400 etc.
  return a < b ? mins >= a && mins < b : mins >= a || mins < b;
}

function parse(text){
  const out = [];
  for(const line of String(text || '').split(/\r?\n/)){
    const c = line.split(';');
    if(c.length < 5) continue;
    const f = parseFloat(c[0]);
    if(!isFinite(f) || !bandOf(f)) continue;
    out.push({ f: Math.round(f), time:c[1], days:c[2], itu:(c[3] || '').trim(), station:(c[4] || '').trim(),
               lang:(c[5] || '').trim(), target:(c[6] || '').trim(), site:(c[7] || '').trim() });
  }
  return out;
}

// ce e în eter acum, câte una pe frecvență (preferăm emisiunile spre Europa)
const forEurope = t => /\bEu|\bCEu|\bEEu|\bSEu|\bWEu|\bROU|\bBal|\bMEu|SEE/.test(t);
// zona care, în principiu, se prinde bine din București: Europa + Orientul Mijlociu, Africa de Nord, Caucaz
const forUs = t => forEurope(t) || /\bME\b|\bNAf|\bCau|\bIRN|\bIRQ|\bTUR/.test(t);
// zonele de pe SCAN ținut apăsat: spre ce zonă emite postul (EiBi „Target”); receptorul e tot acolo
const ZONES = [
  { id:'EU', name:'EUROPA',  test: forUs },
  { id:'WORLD', name:'WORLD', test: () => true, world:true },
  { id:'AF', name:'AFRICA',  test: t => /Af\b|\bAf|NAf|WAf|EAf|SAf|CAf/.test(t) },
  { id:'AS', name:'ASIA',    test: t => /\bAs|SAs|EAs|SEA|CAs|\bFE\b|\bJ\b|\bCHN|\bIND|\bINS|\bPHL|\bTHA|\bKOR|\bTWN|\bAFG|\bPAK|\bBGD|\bMYA|\bVTN/.test(t) },
  { id:'NA', name:'AM.NORD', test: t => /NAm|\bUSA|\bCAN|\bCNA|\bENA|\bWNA|\bMEX/.test(t) },
  { id:'SA', name:'AM.SUD',  test: t => /SAm|LAm|CAm|\bAm\b|\bB\b|\bARG|\bCLM|\bPRU|\bCUB/.test(t) },
  { id:'OC', name:'OCEANIA', test: t => /\bOc|\bAUS|\bNZL|\bPac|\bPNG/.test(t) },
];
// WORLD: marii radiodifuzori internaționali + cei mici dar importanți (un singur post chinezesc: CRI)
const WORLD = [
  [/Voice of America|\bVOA\b/i, 'VOICE OF AMERICA'], [/\bBBC\b/i, 'BBC WORLD SERVICE'], [/R(adio)? Exterior/i, 'RADIO EXTERIOR ESPAÑA'],
  [/R(adio)? Mart[ií]/i, 'RADIO MARTÍ'], [/R(adio)? Rom[aâ]nia Int/i, 'RADIO ROMANIA INT.'], [/Voice of Turkey/i, 'VOICE OF TURKEY'],
  [/Vatican|Vaticana/i, 'RADIO VATICANA'], [/R(adio)? Slovakia/i, 'RADIO SLOVAKIA INT.'], [/R(adio)? Prague|R(adio)? Praha/i, 'RADIO PRAGUE'],
  [/China R(adio)? Int|\bCRI\b/i, 'CHINA RADIO INT.'], [/\bNHK\b/i, 'NHK WORLD'], [/\bKBS World/i, 'KBS WORLD RADIO'],
  [/R(adio)? Taiwan/i, 'RADIO TAIWAN INT.'], [/All India|Akashvani/i, 'ALL INDIA RADIO'], [/Voice of Vietnam$|VO Vietnam$/i, 'VOICE OF VIETNAM'],
  [/R(adio)? Thailand/i, 'RADIO THAILAND'], [/\bIRIB\b|Pars Today|VO ?IRI/i, 'IRIB · PARS TODAY'], [/Voice of Korea/i, 'VOICE OF KOREA'],
  [/R(adio)? Habana/i, 'RADIO HABANA CUBA'], [/\bRNZ\b|R(adio)? New Zealand/i, 'RNZ PACIFIC'], [/Trans World|\bTWR\b/i, 'TRANS WORLD RADIO'],
  [/Adventist|\bAWR\b/i, 'ADVENTIST WORLD RADIO'],
];
const worldOf = station => { if(/DIGITAL/i.test(station)) return null; const w = WORLD.find(([re]) => re.test(station)); return w ? w[1] : null; };
// limbile de pe STEP ținut apăsat (codurile EiBi; o emisiune poate avea mai multe: „E,F”)
const LANGS = [
  { id:'',   name:'TOATE' },   { id:'RO', name:'ROMÂNĂ' },   { id:'E', name:'ENGLEZĂ' },  { id:'F', name:'FRANCEZĂ' },
  { id:'I',  name:'ITALIANĂ' },{ id:'D',  name:'GERMANĂ' },  { id:'S', name:'SPANIOLĂ' },
];
const speaks = (lang, id) => !id || (lang || '').split(/[,\/ ;+-]+/).includes(id);
const isNow = (e, now) => onTime(e.time, now.getUTCHours() * 60 + now.getUTCMinutes()) && onDay(e.days, (now.getUTCDay() + 6) % 7 + 1);
// zona receptorului pe care se ascultă o emisiune: EU dacă e spre noi, altfel prima zonă care se potrivește
const zoneOfTarget = t => (ZONES.find(z => !z.world && z.test(t)) || { id:null }).id;
const decorate = e => Object.assign({}, e, { city: cityOf(e.station, e.itu), band: bandOf(e.f).m });
// WORLD: câte o intrare pe radiodifuzor – emisiunile lui spre Europa (receptorul EU, doar reacord);
// dacă nu are nimic spre Europa acum, cele spre altă zonă (receptorul acelei zone). Frecvența o alege
// apoi radioul (onePerCity): cea care se aude cel mai bine / banda potrivită orei.
function worldNow(list, now = new Date()){
  const by = new Map();                                    // radiodifuzor → zonă → emisiuni
  const seen = new Set();
  for(const e of list){
    if(!isNow(e, now) || seen.has(e.f)) continue;
    const w = worldOf(e.station), z = w && zoneOfTarget(e.target);
    if(!z) continue;
    seen.add(e.f);
    if(!by.has(w)) by.set(w, new Map());
    const zs = by.get(w);
    if(!zs.has(z)) zs.set(z, []);
    zs.get(z).push(Object.assign(decorate(e), { zone:z, world:w }));
  }
  const out = [];
  for(const zs of by.values()){
    // spre Europa dacă are; altfel zona cu cele mai multe emisiuni acum (se aude mai sigur)
    const pick = zs.get('EU') || [...zs.values()].sort((a, b) => b.length - a.length)[0];
    out.push(...pick);
  }
  return out.sort((a, b) => a.f - b.f);
}
// ce urmează pe aceeași frecvență după emisiunea de acum (pentru afișaj): { at:'HH:MM', e } sau null
function nextOn(list, f, now = new Date()){
  const mins = now.getUTCHours() * 60 + now.getUTCMinutes(), dow = (now.getUTCDay() + 6) % 7 + 1;
  let best = null;
  for(const e of list){
    if(e.f !== f) continue;
    const m = /^(\d{2})(\d{2})-/.exec(e.time || ''); if(!m) continue;
    const a = +m[1] * 60 + +m[2];
    let d = (a - mins + 1440) % 1440; if(d === 0) continue;
    if(!onDay(e.days, a < mins ? dow % 7 + 1 : dow)) continue;
    if(!best || d < best.d) best = { d, at: m[1] + ':' + m[2], e };
  }
  return best;
}
function activeNow(list, now = new Date(), zone = 'EU'){
  if(zone === 'WORLD') return worldNow(list, now);
  const inZone = (ZONES.find(z => z.id === zone) || ZONES[0]).test;
  const mins = now.getUTCHours() * 60 + now.getUTCMinutes();
  const dow = (now.getUTCDay() + 6) % 7 + 1;
  const byF = new Map();
  for(const e of list){
    if(!onTime(e.time, mins) || !onDay(e.days, dow) || !inZone(e.target) || /DIGITAL/i.test(e.station)) continue;   // DRM nu se aude pe AM
    const old = byF.get(e.f);
    if(!old || (forEurope(e.target) && !forEurope(old.target))) byF.set(e.f, e);
  }
  return [...byF.values()].sort((a, b) => a.f - b.f).map(e => Object.assign({}, e, { city: cityOf(e.station, e.itu), band: bandOf(e.f).m }));
}

// sezonul curent: A = sfârșitul lui martie → sfârșitul lui octombrie; B = iarna (B26 = iarna 2026/27)
function season(now = new Date()){
  const y = now.getUTCFullYear() % 100, mo = now.getUTCMonth() + 1;
  if(mo >= 4 && mo <= 10) return 'a' + String(y).padStart(2, '0');
  return 'b' + String(mo <= 3 ? y - 1 : y).padStart(2, '0');
}

return { BANDS, bandOf, parse, activeNow, worldNow, nextOn, cityOf, season, onDay, onTime, forUs, ZONES, LANGS, speaks, WORLD };
})();
