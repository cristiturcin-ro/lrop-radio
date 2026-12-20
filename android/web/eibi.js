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
// unde se află o țară (codul ITU din EiBi = țara emițătorului): [lat, lon, nume]
const COUNTRY = {
  AFS:[-28,25,'AFRICA DE SUD'], ALG:[28,3,'ALGERIA'], ALS:[63,-150,'ALASKA'], ARG:[-34,-64,'ARGENTINA'], AUS:[-25,134,'AUSTRALIA'],
  AZR:[38,-28,'AZORE'], B:[-15,-48,'BRAZILIA'], BEL:[50.8,4.4,'BELGIA'], BHR:[26,50.5,'BAHRAIN'], BOL:[-17,-65,'BOLIVIA'],
  CAN:[50,-90,'CANADA'], CHL:[-33,-71,'CHILE'], CHN:[34,108,'CHINA'], CLA:[0,0,'CLANDESTIN'], CLM:[4.6,-74,'COLUMBIA'], CLN:[7,81,'SRI LANKA'],
  CNR:[28,-15.5,'CANARE'], COG:[-1,15,'CONGO'], CTI:[7.5,-5.5,'COASTA DE FILDEȘ'], CUB:[22,-79.5,'CUBA'], CVA:[41.9,12.45,'VATICAN'],
  CYM:[19.3,-81.3,'INSULELE CAYMAN'], CZE:[49.8,15.5,'CEHIA'], D:[51,10,'GERMANIA'], DNK:[56,10,'DANEMARCA'], E:[40,-4,'SPANIA'],
  EGY:[27,30,'EGIPT'], EQA:[-1.5,-78,'ECUADOR'], ETH:[9,39.5,'ETIOPIA'], F:[46.5,2.5,'FRANȚA'], FIN:[63,26,'FINLANDA'], FJI:[-17.8,178,'FIJI'],
  G:[52.5,-1.5,'MAREA BRITANIE'], GRC:[39,22,'GRECIA'], GUM:[13.4,144.8,'GUAM'], HKG:[22.3,114.2,'HONG KONG'], HOL:[52.2,5.3,'OLANDA'],
  HWA:[21,-157,'HAWAII'], I:[42.5,12.5,'ITALIA'], IND:[22,79,'INDIA'], INS:[-2,113,'INDONEZIA'], IRL:[53.3,-8,'IRLANDA'], IRN:[32.5,53.5,'IRAN'],
  ISL:[65,-18,'ISLANDA'], ISR:[31.5,35,'ISRAEL'], J:[36,138.5,'JAPONIA'], KEN:[0.5,37.9,'KENYA'], KOR:[36.5,127.8,'COREEA DE SUD'],
  KRE:[40,127,'COREEA DE NORD'], KWT:[29.3,47.7,'KUWEIT'], LBR:[6.4,-9.4,'LIBERIA'], MDG:[-19,46.7,'MADAGASCAR'], MEX:[23,-102,'MEXIC'],
  MLA:[3.5,108,'MALAEZIA'], MLI:[17,-4,'MALI'], MNG:[46.9,103.8,'MONGOLIA'], MYA:[21,96,'MYANMAR'], NCG:[12.8,-85,'NICARAGUA'], NOR:[61,9,'NORVEGIA'],
  NZL:[-41,174,'NOUA ZEELANDĂ'], OCE:[-17.6,-149.5,'POLINEZIA'], PAK:[30,70,'PAKISTAN'], PHL:[12.5,122,'FILIPINE'], PNR:[8.5,-80,'PANAMA'],
  POL:[52,19.5,'POLONIA'], PRU:[-10,-75,'PERU'], PTR:[18.2,-66.5,'PUERTO RICO'], ROU:[45.9,24.9,'ROMÂNIA'], RUS:[56,38,'RUSIA'], S:[60,15,'SUEDIA'],
  SEN:[14.5,-14.5,'SENEGAL'], SEY:[-4.7,55.5,'SEYCHELLES'], SNG:[1.35,103.8,'SINGAPORE'], SOM:[5,46,'SOMALIA'], SUI:[46.8,8.2,'ELVEȚIA'],
  SVK:[48.7,19.7,'SLOVACIA'], SWZ:[-26.5,31.5,'ESWATINI'], TCD:[15,19,'CIAD'], THA:[15,101,'THAILANDA'], TRD:[10.5,-61.3,'TRINIDAD'],
  TUR:[39,35,'TURCIA'], TWN:[23.7,121,'TAIWAN'], USA:[38,-97,'SUA'], UZB:[41.4,64.6,'UZBEKISTAN'], VTN:[16,107,'VIETNAM'], VUT:[-16,167,'VANUATU'],
  ASC:[-7.9,-14.4,'ASCENSION'], ATN:[12.2,-68.3,'BONAIRE'], STP:[0.3,6.7,'SAO TOME'], MDR:[32.7,-17,'MADEIRA'], NIG:[9,8,'NIGERIA'],
  ARS:[24,45,'ARABIA SAUDITĂ'], UAE:[24,54,'EMIRATE'], OMA:[21,57,'OMAN'], AFG:[34,67,'AFGANISTAN'], NPL:[28,84,'NEPAL'], BGD:[24,90,'BANGLADESH'],
  UKR:[49,32,'UCRAINA'], BUL:[42.7,25.5,'BULGARIA'], HNG:[47,19.5,'UNGARIA'], AUT:[47.5,14.5,'AUSTRIA'], POR:[39.5,-8,'PORTUGALIA'],
  ALB:[41,20,'ALBANIA'], SRB:[44,21,'SERBIA'], MDA:[47,28.5,'MOLDOVA'], VEN:[7,-66,'VENEZUELA'], URG:[-33,-56,'URUGUAY'], PRG:[-23,-58,'PARAGUAY'],
  SDN:[15,30,'SUDAN'], ZMB:[-14,28,'ZAMBIA'], ZWE:[-19,30,'ZIMBABWE'], MOZ:[-18,35,'MOZAMBIC'], AGL:[-12,18,'ANGOLA'], TZA:[-6,35,'TANZANIA'],
  UGA:[1.3,32.3,'UGANDA'], GHA:[7.9,-1,'GHANA'], CME:[5.7,12.7,'CAMERUN'], ERI:[15,39,'ERITREEA'], PNG:[-6,145,'PAPUA N. GUINEE'], SLM:[-9.6,160,'INSULELE SOLOMON'],
};
// unde se ascultă emisiunile spre o zonă (ținta EiBi)
const TARGET = {
  FE:[35,125], SEA:[12,105], NAm:[40,-95], SAs:[22,79], Oc:[-25,140], EAf:[0,37], WAf:[10,-5], SAm:[-15,-55], CAs:[42,65], ENA:[38,-78],
  WNA:[40,-115], WOc:[-5,150], CAf:[2,20], Sib:[60,100], SAf:[-28,25], LAm:[0,-70], Af:[5,20], Car:[18,-72], CAm:[14,-87], Am:[10,-75],
  NIn:[28,77], SIn:[12,78], NOc:[10,150], CIS:[55,50], Tib:[31,88], NAs:[60,90], SOc:[-40,170], EOc:[-15,-150], Tas:[-42,147], As:[30,90],
  NAO:[45,-30], CNA:[45,-90], SSD:[7,30],
};
// emițătorul unei emisiuni (EiBi Remarks: „c” = emițătorul c al țării, „/USA-o” = emițătorul o din SUA,
// nimic = emițătorul principal al țării), din eibi-sites.js; null dacă nu se știe
function siteOf(e){
  const S = window.EIBI_SITES || {}, m = /^\/([A-Z]{1,3})(?:-([A-Za-z0-9]{1,3}))?$/.exec(e.site || '');
  const [itu, code] = m ? [m[1], m[2] || ''] : [e.itu, /^[A-Za-z0-9]{1,3}$/.test(e.site || '') ? e.site : ''];
  const c = S[itu] && S[itu][code];
  return c ? { lat:c[0], lon:c[1] } : null;
}
const r1 = x => Math.round(x * 10) / 10;
// locul unde se ascultă o emisiune: 'EU' = receptoarele Europei (spre noi), altfel { lat, lon }:
// posturile locale (ținta = țara lor) lângă emițător, celelalte în zona spre care emit
function placeOf(e){
  const t = (e.target || '').trim();
  if(forUs(t)) return 'EU';
  const s = siteOf(e), here = s && { lat:r1(s.lat), lon:r1(s.lon), site:true };
  if(here && (!t || t === e.itu)) return here;
  const c = COUNTRY[t] || TARGET[t] || TARGET[t.split(/[,\s]/)[0]] || (!t ? COUNTRY[e.itu] : null);
  const k = !(c && (c[0] || c[1])) && Object.keys(TARGET).find(k => new RegExp('\\b' + k).test(t));
  const tgt = c && (c[0] || c[1]) ? { lat:c[0], lon:c[1] } : k ? { lat:TARGET[k][0], lon:TARGET[k][1] } : null;
  if(!tgt) return here || 'EU';
  // emisiune regională (emițătorul la < 1500 km de centrul țintei): lângă emițător; altfel în zona-țintă
  return here && kmBetween(s.lat, s.lon, tgt.lat, tgt.lon) < REGIONAL_KM ? here : tgt;
}
const REGIONAL_KM = 1500;
function kmBetween(a, b, c, d){
  const r = Math.PI / 180, x = Math.sin((c - a) * r / 2) ** 2 + Math.cos(a * r) * Math.cos(c * r) * Math.sin((d - b) * r / 2) ** 2;
  return 2 * 6371 * Math.asin(Math.sqrt(x));
}
const countryName = itu => (COUNTRY[itu] || [0, 0, itu])[2];
// nu sunt radiodifuzori: meteo, numere, balize, bruiaj, semnal orar, militari
const UTILITY = /volmet|numbers|\bspy\b|marker|jammer|\bwx\b|meteo|\bfax\b|control|navy|coast ?guard|military|ejercito|air ?force|\bwwvh?\b|\bchu\b|time sig|\bVM[CW]\b|news service|beacon|\brttys?\b|digital|\bLOL\b|radio rural/i;
// posturi religioase: nu intră ca post local al unei țări
const RELIGIOUS = /mission[aá]r|evang[eé]l|gospel|christ|crist[oa]|igreja|iglesia|church|b[ií]bli|\bbible|faith|jesus|\bdeus\b|\bdios\b|adventist|novo tempo|aparecida|cat[oó]lic|ministr|new life|living water|reach beyond|\bHCJB\b|\bFEBC\b|\bELWA\b|\bKNLS\b|\bMWV\b|world voice|\bWEWN\b|\bEWTN\b|\bWHRI\b|\bWWCR\b/i;
// posturi de știri / radioul public național: întâi, ca post local al unei țări
const NEWS = /naci?onal|national|nasional|\bnews\b|not[ií]cias|informa|state radio|voice of|exterior|\bR(adio)?\.? ?\w+ Int|\b(RTM|RTV|RNE|SLBS|ZBC|ZNBC|NBC|PBS|ORTM|RTB)\b|radyo pilipinas|myanma radio|radio cairo/i;
const plain = t => (t || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
const isNews = (name, itu) => NEWS.test(name) || plain(name).includes(plain(countryName(itu)).slice(0, 5));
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
  const big = new Map(), local = new Map(), bigItu = new Set();     // radiodifuzor → loc → emisiuni; țară → post → emisiuni
  const seen = new Set();
  const at = (e, extra) => Object.assign(decorate(e), { place: placeOf(e) }, extra);
  for(const e of list){
    if(!isNow(e, now) || seen.has(e.f) || UTILITY.test(e.station)) continue;
    const w = worldOf(e.station);
    if(w){
      seen.add(e.f); bigItu.add(e.itu);
      const p = placeOf(e), k = p === 'EU' ? 'EU' : 'X';
      if(!big.has(w)) big.set(w, { EU:[], X:[] });
      big.get(w)[k].push(at(e, { world:w, group:w }));
      continue;
    }
    if(!COUNTRY[e.itu] || e.itu === 'CLA' || RELIGIOUS.test(e.station)) continue;
    seen.add(e.f);
    if(!local.has(e.itu)) local.set(e.itu, new Map());
    const st = local.get(e.itu), name = e.station.toUpperCase();
    if(!st.has(name)) st.set(name, []);
    st.get(name).push(e);
  }
  const out = [];
  // marii radiodifuzori: spre Europa dacă au, altfel cealaltă emisiune (ascultată în zona ei)
  for(const o of big.values()) out.push(...(o.EU.length ? o.EU : o.X));
  // câte un post pentru fiecare altă țară (fără cele religioase): întâi știrile / radioul public,
  // apoi cel local (ținta = țara lui), apoi cel cu cele mai multe frecvențe acum
  for(const [itu, st] of local){
    if(bigItu.has(itu) || (itu === 'CHN')) continue;                 // China: doar CRI
    const home = e => e.target === itu || !e.target;
    const best = [...st.entries()].sort((a, b) =>
      (isNews(b[0], itu) - isNews(a[0], itu)) || (b[1].some(home) - a[1].some(home)) || (b[1].length - a[1].length) || a[0].localeCompare(b[0]))[0];
    const [name, es] = best;
    // orașul: capitala țării (numele postului poate semăna cu al altuia, ex. „RRI Cusco”, „RTM”)
    out.push(...es.map(e => at(e, { world: name, group: 'C:' + itu, city: CAPITAL[itu] || countryName(itu) })));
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

return { BANDS, bandOf, parse, activeNow, worldNow, nextOn, placeOf, siteOf, countryName, COUNTRY, RELIGIOUS, NEWS, cityOf, season, onDay, onTime, forUs, ZONES, LANGS, speaks, WORLD };
})();
