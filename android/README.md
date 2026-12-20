# LROP Radio – aplicația Android

Aceeași interfață ca `mobile.html`, dar sunetul îl redă telefonul (serviciu în prim-plan, Media3):
merge cu ecranul blocat, are notificare cu ◀ ▶ și pauză, butoane Bluetooth, Wi-Fi lock și
reconectare automată. În plus: banda **SW** (unde scurte prin KiwiSDR) cu scala de radio vechi și
canale de aviație HF (VOLMET, Shanwick).

## Instalare
Pe telefon: **https://github.com/cristiturcin-ro/lrop-radio/releases/latest/download/lrop-radio.apk**
→ Deschide → Instalează. Prima dată Android cere voie „aplicații din surse necunoscute” pentru browser.
O versiune nouă se instalează peste cea veche, cu setările păstrate.

Fiecare push pe `main` construiește un APK nou și îl pune în Releases (GitHub Actions,
`.github/workflows/android.yml`). Pe alte branch-uri APK-ul apare doar ca artifact al rulării.
Semnarea folosește secretele repo-ului: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Ce e diferit față de site
- **Afișajul e altul** (`web/dash.js`), același pe AIR și pe SW, în stilul bordurilor de mașină din anii '90:
  portocaliu `#FF7E00` pe negru. Antena, SQL, VOL și scala dispar (volumul = butoanele telefonului; squelch-ul
  rămâne la valoarea salvată, MON îl deschide).
- **LIGHT − / +**: 5 trepte, ținute minte, pe tot radioul (afișaj, butoane, carcasă), pe ambele benzi.
- **AIR**: PWR · LIGHT · BAND / ◀ · SCAN · ▶ / MON · CH/VFO · STEP; LOCK = PWR ținut apăsat. Rânduri: ORA LOC,
  SURSA, INFO, SQUELCH, REȚEA; jos grupurile (o atingere = primul canal din grup).
- **SW**: PWR · LIGHT · BAND / ◀ · SCAN · ▶ / LANG · LOCK. Rânduri: LIMBĂ → țintă, PROGRAM, URMEAZĂ, ȚARA,
  RECEPTOR (locul și câți ascultă), REȚEA; S-metrul real; jos benzile 49–16 m. Atingere pe rândul CH = lista.
- **O singură regiune, WORLD**: marii radiodifuzori (VOA, BBC, REE, Radio Martí, RRI, Voice of Turkey, Vatican,
  Radio Slovakia, Radio Prague, CRI – singurul chinezesc –, NHK, KBS, RTI, AIR India, Voice of Vietnam,
  Radio Thailand, IRIB, Voice of Korea, Radio Habana Cuba, RNZ Pacific, TWR, AWR) + **câte un post local
  pentru fiecare altă țară** care emite acum: întâi postul de știri / radioul public național (după nume),
  apoi ținta în propria țară, apoi cele mai multe frecvențe. Posturile religioase nu intră.
  LANG filtrează după limbă (TOATE, RO, E, F, I, D, S).
- **Receptorul se alege pentru fiecare post**: emisiunile spre Europa → receptoarele Europei (`&z=EU`,
  `kiwi/Fixed.kt`, cel mai apropiat de București întâi). Posturile locale și emisiunile regionale (emițătorul la
  < 1500 km de centrul țintei) → **lângă emițător**; emisiunile spre alt continent → în zona-țintă (`&at=lat,lon`).
  Emițătorul vine din codul EiBi (coloana Remarks) și tabelul `web/eibi-sites.js`, generat din README-ul EiBi cu
  `tools/eibi-sites.py`. `KiwiDirectory.near`: **cel mai apropiat receptor întâi** (cu locuri libere, SNR ≥ 12 dB;
  sub 25 km diferență cei cu mai mulți ascultători), la urmă receptorul fixat al continentului. Același loc =
  aceeași conexiune (doar un acord nou); alt emițător = reconectare de 1–2 s. Rândul RECEPTOR arată distanța
  până la emițător. Rezervele: fără sunet în 5 s, plin sau două căderi la rând → următorul.
- **BAND ținut apăsat** = lista receptoarelor KiwiSDR (Europa, după distanță), cu **căutare după țară sau oraș**
  (și în română: „Brazilia”, „Ungaria”…) în toată lista publică; atingi unul ca să-l fixezi, AUTOMAT îl eliberează.
- Ce se aude se măsoară pe receptorul Europei, doar pentru posturile ascultate acolo: pe Wi-Fi la 10 minute,
  pe date mobile doar la intrarea pe SW.
- **Date mobile** (mașină): sunetul pornește de la ~2 s în buffer (pe Wi-Fi 0,5 s) și ține până la ~4 s,
  ca sughițurile rețelei să nu se audă.
- Dacă receptorul închide conexiunea, radioul rămâne pe același post și se reconectează (nu sare pe următorul).
- SCAN pe canale îl face serviciul, deci merge și cu ecranul blocat.
- Jurnalul (ține apăsat pe afișaj) arată și evenimentele native, marcate cu ▸.

## Cum e făcută
- `web/` – fișiere doar pentru aplicație: `app-bridge.js` (legătura cu partea nativă), `band.js`
  (BAND, lista WORLD, limba), `dash.js` (afișajul AIR/SW), `eibi.js` (programul EiBi), `eibi-sites.js` (emițătoarele EiBi), `app-channels.js` (canalele HF).
  Restul interfeței (`mobile.html`, `channels.js`…) se copiază la build din rădăcina repo-ului.
- `app/src/main/java/ro/lrop/radio/` – `MainActivity` (WebView), `Bridge` (`window.LropNative`),
  `RadioService` (Media3), `Reconnector`, `NoisePlayer`, `EiBi`, iar în `kiwi/` clientul KiwiSDR,
  lista de receptoare și măsurarea spectrului.

## Depanare
- Telefonul legat prin USB, cu „Depanare USB” pornită → în Chrome pe laptop `chrome://inspect`:
  consola și pagina aplicației, în timp real.
- Jurnalul nativ: `adb logcat -s LropRadio`
- Build local: `cd android && ./gradlew assembleRelease testReleaseUnitTest` (JDK 17+, Android SDK 35).
